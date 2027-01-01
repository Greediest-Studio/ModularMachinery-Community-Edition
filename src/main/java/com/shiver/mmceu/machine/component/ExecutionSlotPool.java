package com.shiver.mmceu.machine.component;

import static com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;

import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import com.shiver.mmceu.machine.RecipeDriver;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;

public final class ExecutionSlotPool {
    public enum SlotState {
        IDLE,
        TIMED_WAIT,
        ACTIVE_TICK,
        OUTPUT_BLOCKED
    }

    public static class TickCost {
        private final LongEnergyStorage energy;
        private final long fe;
        private final FlatFluidStorage fluid;
        private final int tank, amount;
        private final FluidStack template;

        public TickCost(LongEnergyStorage energy, long fe, FlatFluidStorage fluid, int tank, FluidStack cost) {
            if (fe < 0
                    || (fe > 0 && energy == null)
                    || (cost != null
                            && (cost.amount <= 0 || fluid == null || tank < 0 || tank >= fluid.getTankCount()))) {
                throw new IllegalArgumentException("Invalid cost");
            }
            this.energy = energy;
            this.fe = fe;
            this.fluid = fluid;
            this.tank = tank;
            template = cost == null ? null : cost.copy();
            amount = cost == null ? 0 : cost.amount;
        }

        public BlockingReason debit() {
            if (fe > 0 && energy.extractEnergyLong(fe, true) != fe) {
                return BlockingReason.ENERGY_INSUFFICIENT;
            }
            if (amount > 0 && !fluid.consumeExact(tank, template, amount, true)) {
                return BlockingReason.MISSING_INPUT;
            }
            if (fe > 0) {
                energy.extractEnergyLong(fe, false);
            }
            if (amount > 0) {
                fluid.consumeExact(tank, template, amount, false);
            }
            return BlockingReason.NONE;
        }
    }

    public final class Slot implements ExecutionSlotView {
        @Override
        public long energyPerTick(boolean input) {
            return driver.energyPerTick(index, input);
        }

        @Override
        public java.util.List<com.shiver.mmceu.api.machine.ExecutionPreview> outputPreview() {
            return driver.outputPreview(index);
        }

        @Override
        public java.util.List<net.minecraft.item.ItemStack> dynamicOutputs() {
            return driver.dynamicOutputs(index);
        }

        private final int index;
        private final ResourceLocation preset;
        private final String threadName;
        private SlotState state = SlotState.IDLE;
        private ResourceLocation recipe, last;
        private int parallel;
        private long start, duration, elapsed, resumed;
        private boolean perTick, recipeEvent, factoryEvent;
        private TickCost cost;
        private boolean skipProgress, completing;

        public void progress(long value, long total) {
            if (!active() || total < 1 || value < 0 || state == SlotState.OUTPUT_BLOCKED) {
                return;
            }
            duration = total;
            elapsed = Math.min(value, total);
            resumed = tile.currentTick();
            driver.progressChanged(this);
            if (timedWait()) {
                tile.refreshEvents();
            }
            tile.slotsChanged();
        }

        public void preventProgress() {
            skipProgress = true;
        }

        public void stall(BlockingReason reason) {
            skipProgress = true;
            if (reason != null && reason != BlockingReason.NONE) {
                stalled = reason;
                applyFailurePolicy(this);
                driver.stalled(this, reason.name());
            }
        }

        public void modifiersChanged() {
            driver.invalidateInventory();
            tile.requestSearch();
        }

        public void abort() {
            clear();
            tile.slotsChanged();
            tile.requestSearch();
        }

        private Slot(int index) {
            this.index = index;
            preset = driver.presetRecipe(index);
            String core = "";
            if (tile != null && tile.structure() != null && tile.structure().definition != null) {
                List<String> cores = tile.structure().definition.meta.coreThreads;
                if (index < cores.size() && cores.get(index) != null) {
                    core = cores.get(index);
                }
            }
            threadName = core;
        }

        public String threadName() {
            return threadName;
        }

        public ResourceLocation presetRecipe() {
            return preset;
        }

        public SlotState state() {
            return state;
        }

        public ResourceLocation lastRecipe() {
            return last;
        }

        @Override
        public int slotIndex() {
            return index;
        }

        @Override
        public boolean active() {
            return state != SlotState.IDLE;
        }

        @Override
        public int parallelism() {
            return parallel;
        }

        @Override
        public long startTick() {
            return start;
        }

        @Override
        public long durationTicks() {
            return duration;
        }

        @Override
        public long elapsedTicks() {
            return timedWait() && !paused
                    ? Math.min(duration, elapsed + Math.max(0, tile.currentTick() - resumed))
                    : elapsed;
        }

        @Override
        public ResourceLocation recipeId() {
            return recipe;
        }

        @Override
        public boolean timedWait() {
            return state == SlotState.TIMED_WAIT;
        }

        private void transition(SlotState next) {
            if (state == next) return;
            state = next;
            occupied.set(index, next != SlotState.IDLE);
            ticking.set(index, next == SlotState.ACTIVE_TICK);
            timed.set(index, next == SlotState.TIMED_WAIT);
            blocked.set(index, next == SlotState.OUTPUT_BLOCKED);
        }

        private void clear() {
            if (active()) {
                driver.release(index);
            }
            transition(SlotState.IDLE);
            recipe = null;
            cost = null;
            parallel = 0;
            start = duration = elapsed = resumed = 0;
            perTick = recipeEvent = factoryEvent = false;
        }
    }

    private final TileController tile;
    private final RecipeDriver driver;
    // Avoid allocating millions of idle Slot objects when several MK6 multipliers stack.
    // The logical capacity is unchanged. Materialize subsequent pages as the pool fills.
    private static final int INITIAL_SLOTS = 64;
    private final int coreCount;
    private final BitSet occupied = new BitSet();
    private final BitSet ticking = new BitSet();
    private final BitSet timed = new BitSet();
    private final BitSet blocked = new BitSet();
    private final BitSet history = new BitSet();
    private int baseCapacity, extraCapacity;
    private Slot[] slots;
    private List<Slot> view;
    private boolean paused = true;
    private BlockingReason stalled = BlockingReason.NONE;
    private int searchFrom;

    public ExecutionSlotPool(TileController tile, RecipeDriver driver, int capacity) {
        this.tile = tile;
        this.driver = driver;
        this.baseCapacity = Math.max(1, capacity);
        coreCount = tile == null || tile.structure() == null || tile.structure().definition == null
                ? 0
                : tile.structure().definition.meta.coreThreads.size();
        slots = new Slot[Math.min(this.baseCapacity, Math.max(coreCount + 1, INITIAL_SLOTS))];
        for (int i = 0; i < slots.length; i++) {
            slots[i] = new Slot(i);
        }
        view = Collections.unmodifiableList(Arrays.asList(slots));
    }

    public int baseCapacity() {
        return baseCapacity;
    }

    public int capacity() {
        return (int) Math.min(Integer.MAX_VALUE, (long) baseCapacity + extraCapacity);
    }

    public int extraCapacity() {
        return extraCapacity;
    }

    public int nextActive(int first) {
        return occupied.nextSetBit(first);
    }

    public int activeCount() {
        return occupied.cardinality();
    }

    // Grow geometrically, or far enough to cover a sparse restored index.
    private void grow(int index) {
        if (index < slots.length || index >= capacity()) return;
        resize(null, (int) Math.min(capacity(), Math.max((long) index + 1, 2L * slots.length)));
    }

    private void growIfFull() {
        // After a capacity increase, any slot can be the last one to fill.
        if (slots.length < capacity() && occupied.nextClearBit(0) >= slots.length) {
            grow(slots.length);
        }
    }

    public boolean ensureSlot(int index) {
        if (index < 0 || index >= capacity()) return false;
        grow(index);
        return true;
    }

    public void setExtraCapacity(int extra, MachineRuntimeScheduler scheduler) {
        extraCapacity = Math.max(0, extra);
        resize(scheduler);
    }

    public void setBaseCapacity(int base, MachineRuntimeScheduler scheduler) {
        baseCapacity = Math.max(0, base);
        resize(scheduler);
    }

    private void resize(MachineRuntimeScheduler scheduler) {
        resize(scheduler, Math.max(Math.max(coreCount + 1, INITIAL_SLOTS), slots.length));
        growIfFull();
    }

    private void resize(MachineRuntimeScheduler scheduler, int requested) {
        int target = (int) Math.min((long) baseCapacity + extraCapacity, requested);
        if (target == slots.length) {
            return;
        }
        Slot[] next = new Slot[target];
        int keep = Math.min(slots.length, target);
        System.arraycopy(slots, 0, next, 0, keep);
        for (int i = keep; i < target; i++) {
            next[i] = new Slot(i);
        }
        for (int i = target; i < slots.length; i++) {
            Slot removed = slots[i];
            if (removed.timedWait() && scheduler != null) {
                scheduler.cancelTimedSlot(tile, removed.index);
            }
            removed.clear();
        }
        if (target < slots.length) history.clear(target, slots.length);
        slots = next;
        view = Collections.unmodifiableList(Arrays.asList(slots));
        tile.slotsChanged();
        tile.requestSearch();
    }

    public List<Slot> view() {
        return view;
    }

    public BlockingReason stalled() {
        return stalled;
    }

    public static int availableParallelism(List<Slot> slots, int total, int target, boolean even) {
        return availableParallelism(slots, null, total, target, even);
    }

    public int availableParallelism(int total, int target, boolean even) {
        return availableParallelism(view, occupied, total, target, even);
    }

    private static int availableParallelism(List<Slot> slots, BitSet active, int total, int target, boolean even) {
        if (slots.size() <= 1) {
            return Math.max(1, total);
        }
        int count = 1, rank = 0;
        for (int i = active == null ? 0 : active.nextSetBit(0);
                i >= 0 && i < slots.size();
                i = active == null ? i + 1 : active.nextSetBit(i + 1)) {
            Slot slot = slots.get(i);
            if (i == target || !slot.active()) continue;
            if (even) {
                count++;
                if (i < target) rank++;
            } else {
                total -= Math.max(0, slot.parallelism() - 1);
                if (total <= 1) return 1;
            }
        }
        return even ? Math.max(1, total / count + (rank < total % count ? 1 : 0)) : Math.max(1, total);
    }

    public static int equalizedParallelCap(List<Slot> slots, int totalCap) {
        return availableParallelism(slots, totalCap, 0, true);
    }

    public int freeSlot() {
        int free = occupied.nextClearBit(0);
        return free < slots.length ? free : -1;
    }

    public boolean has(SlotState state) {
        switch (state) {
            case IDLE:
                return freeSlot() >= 0;
            case TIMED_WAIT:
                return !timed.isEmpty();
            case ACTIVE_TICK:
                return !ticking.isEmpty();
            case OUTPUT_BLOCKED:
                return !blocked.isEmpty();
            default:
                throw new AssertionError(state);
        }
    }

    public void resetSearchCursor() {
        searchFrom = 0;
    }

    public void advanceSearchCursor(int nextSlotIndex) {
        searchFrom = Math.max(0, nextSlotIndex);
    }

    public SearchProposal prepare(SearchVersionSnapshot versions, long tick) {
        int start = searchFrom < slots.length ? searchFrom : 0;
        searchFrom = 0;
        for (int i = occupied.nextClearBit(start); i < slots.length; i = occupied.nextClearBit(i + 1)) {
            Slot slot = slots[i];
            SearchProposal input = driver.prepare(tile, slot.index, versions, tick);
            if (input != null) {
                return input;
            }
        }
        return null;
    }

    public boolean start(RecipeDriver.Start proposal, long tick) {
        if (!tile.checkHatchPresence()) {
            return false;
        }
        if (proposal.slotIndex < 0 || proposal.slotIndex >= slots.length || slots[proposal.slotIndex].active()) {
            return false;
        }
        if (tile.monitorsHatches()) {
            tile.checkHatches();
        }
        Slot slot = slots[proposal.slotIndex];
        if (slot.preset != null && !slot.preset.equals(proposal.recipe)) {
            return false;
        }
        TickCost cost = proposal.hasPerTickRequirement ? driver.bindStart(tile, proposal) : null;
        if ((proposal.hasPerTickRequirement && cost == null) || !driver.commit(tile, proposal)) {
            return false;
        }
        slot.recipe = slot.last = proposal.recipe;
        history.set(slot.index);
        slot.start = slot.resumed = tick;
        slot.duration = proposal.durationTicks;
        slot.parallel = proposal.parallelism;
        if (proposal.timedWait()) {
            startTimedSlot(slot);
        } else {
            startActiveSlot(slot, proposal, cost);
        }
        driver.started(slot);
        growIfFull();
        tile.slotsChanged();
        return true;
    }

    private void startTimedSlot(Slot slot) {
        slot.transition(SlotState.TIMED_WAIT);
    }

    private void startActiveSlot(Slot slot, RecipeDriver.Start proposal, TickCost cost) {
        slot.transition(SlotState.ACTIVE_TICK);
        slot.cost = cost;
        slot.perTick = proposal.hasPerTickRequirement;
        slot.recipeEvent = proposal.hasRecipeTickEvent;
        slot.factoryEvent = proposal.hasFactoryRecipeTickEvent;
    }

    public void refreshEvents(MachineRuntimeScheduler scheduler) {
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            Slot s = slots[i];
            if (s.state == SlotState.OUTPUT_BLOCKED) {
                continue;
            }
            long elapsed = s.elapsedTicks();
            if (scheduler != null && s.timedWait()) {
                scheduler.cancelTimedSlot(tile, s.index);
            }
            s.elapsed = elapsed;
            s.resumed = tile.currentTick();
            s.recipeEvent = driver.recipeEvents(s.recipe);
            s.factoryEvent = driver.factoryEvents(s.recipe);
            s.transition(s.perTick || s.recipeEvent || s.factoryEvent ? SlotState.ACTIVE_TICK : SlotState.TIMED_WAIT);
        }
        if (scheduler != null) {
            rebind(scheduler);
        }
    }

    public void onModifiersChanged(ModifierLedger.ResolvedModifiers modifiers, MachineRuntimeScheduler scheduler) {
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            Slot slot = slots[i];
            if (slot.completing || slot.state == SlotState.OUTPUT_BLOCKED) {
                continue;
            }
            long elapsed = slot.elapsedTicks();
            long duration = driver.recalculate(slot, modifiers);
            if (slot.timedWait() && scheduler != null) {
                scheduler.cancelTimedSlot(tile, slot.index);
            }
            slot.duration = duration;
            slot.elapsed = Math.min(duration, elapsed);
            slot.resumed = tile.currentTick();
            if (elapsed >= duration && tile.canRun() && !tile.progressPaused()) {
                completeSlot(slot.index);
            } else if (slot.timedWait()) {
                if (scheduler != null) {
                    scheduler.restoreSlots(tile, has(SlotState.ACTIVE_TICK), slot.index, duration - slot.elapsed);
                }
            } else if (slot.perTick && tile.canRun()) {
                slot.cost = driver.bind(tile, slot.recipe, slot.index, slot.parallel);
            }
        }
        tile.slotsChanged();
    }

    public boolean tickActiveSlots(long tick) {
        stalled = BlockingReason.NONE;
        for (int i = ticking.nextSetBit(0); i >= 0; i = ticking.nextSetBit(i + 1)) {
            Slot slot = slots[i];
            if (slot.start == tick) {
                continue;
            }
            if (tile.progressPaused()) {
                break;
            }
            slot.skipProgress = false;
            if (slot.active() && slot.factoryEvent) {
                driver.beforeFactoryTick(slot);
            }
            if (slot.skipProgress || slot.state != SlotState.ACTIVE_TICK) {
                continue;
            }
            if (slot.perTick) {
                BlockingReason reason = slot.cost == null ? BlockingReason.MISSING_INPUT : slot.cost.debit();
                if (reason != BlockingReason.NONE) {
                    stalled = reason;
                    applyFailurePolicy(slot);
                    driver.stalled(slot, reason.name());
                    continue;
                }
            }
            if (slot.recipeEvent) {
                driver.recipeTick(tile, slot, tick);
            }
            if (slot.skipProgress || slot.state != SlotState.ACTIVE_TICK) continue;
            slot.elapsed++;
            if (slot.active() && slot.factoryEvent) driver.factoryTick(tile, slot, tick);
            if (slot.state == SlotState.ACTIVE_TICK && slot.elapsed >= slot.duration) {
                completeSlot(slot.index);
            }
        }
        return has(SlotState.ACTIVE_TICK);
    }

    private void applyFailurePolicy(Slot slot) {
        com.shiver.mmceu.structure.spec.MachineBehaviorSpec.FailurePolicy policy =
                tile.structure() != null && tile.structure().definition != null
                        ? tile.structure().definition.behavior.failurePolicy
                        : com.shiver.mmceu.structure.spec.MachineBehaviorSpec.FailurePolicy.STILL;
        switch (policy) {
            case RESET:
                if (slot.elapsed != 0) {
                    slot.elapsed = 0;
                    driver.progressChanged(slot);
                    tile.slotsChanged();
                }
                break;
            case DECREASE:
                if (slot.elapsed > 0) {
                    slot.elapsed--;
                    driver.progressChanged(slot);
                    tile.slotsChanged();
                }
                break;
            case STILL:
            default:
                break;
        }
    }

    public void completeSlot(int index) {
        Slot slot = slots[index];
        if (!slot.active() || slot.completing) {
            return;
        }
        if (!tile.checkHatchPresence()) {
            return;
        }
        boolean wasActive = slot.state == SlotState.ACTIVE_TICK;
        slot.elapsed = slot.duration;
        boolean blocked = slot.state == SlotState.OUTPUT_BLOCKED;
        slot.completing = true;
        boolean finished;
        try {
            finished = driver.finish(tile, slot);
        } finally {
            slot.completing = false;
        }
        if (!slot.active()) return;
        if (finished) {
            slot.clear();
        } else {
            slot.transition(SlotState.OUTPUT_BLOCKED);
            slot.cost = null;
            if (blocked) {
                return;
            }
        }
        tile.slotsChanged();
        if (wasActive && has(SlotState.ACTIVE_TICK)) {
            tile.requestSearch();
        }
    }

    public void retryOutputs() {
        for (int i = blocked.nextSetBit(0); i >= 0; i = blocked.nextSetBit(i + 1)) {
            Slot slot = slots[i];
            completeSlot(slot.index);
        }
    }

    public void pause(boolean value) {
        if (paused == value) {
            return;
        }
        for (int i = timed.nextSetBit(0); i >= 0; i = timed.nextSetBit(i + 1)) {
            Slot s = slots[i];
            if (value) {
                s.elapsed = s.elapsedTicks();
            } else {
                s.resumed = tile.currentTick();
            }
        }
        paused = value;
    }

    public void unbind() {
        pause(true);
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            Slot slot = slots[i];
            slot.cost = null;
        }
    }

    public void rebind(MachineRuntimeScheduler scheduler) {
        boolean active = has(SlotState.ACTIVE_TICK);
        scheduler.restoreSlots(tile, active, -1, 0);
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            Slot s = slots[i];
            if (s.timedWait()) {
                scheduler.restoreSlots(tile, active, s.index, s.duration - s.elapsedTicks());
            }
            if (s.state == SlotState.ACTIVE_TICK && s.perTick) {
                s.cost = driver.bind(tile, s.recipe, s.index, s.parallel);
            }
        }
    }

    public void cancelAll(MachineRuntimeScheduler scheduler) {
        for (int i = occupied.nextSetBit(0); i >= 0; i = occupied.nextSetBit(i + 1)) {
            Slot s = slots[i];
            if (s.timedWait() && scheduler != null) {
                scheduler.cancelTimedSlot(tile, s.index);
            }
            s.clear();
        }
        stalled = BlockingReason.NONE;
        if (scheduler != null) {
            scheduler.restoreSlots(tile, false, -1, 0);
        }
        tile.slotsChanged();
    }

    public void write(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (int i = history.nextSetBit(0); i >= 0; i = history.nextSetBit(i + 1)) {
            Slot s = slots[i];
            NBTTagCompound data = new NBTTagCompound();
            data.setInteger("Index", s.index);
            if (s.last != null) {
                data.setString("Last", s.last.toString());
            }
            if (s.active()) {
                data.setString("State", s.state.name());
                data.setString("Recipe", s.recipe.toString());
                data.setInteger("Parallel", s.parallel);
                data.setLong("Start", s.start);
                data.setLong("Duration", s.duration);
                data.setLong("Elapsed", s.elapsedTicks());
                data.setBoolean("Cost", s.perTick);
                data.setBoolean("RecipeEvent", s.recipeEvent);
                data.setBoolean("FactoryEvent", s.factoryEvent);
                driver.save(s.index, data);
            }
            list.appendTag(data);
        }
        tag.setInteger("BaseSlots", baseCapacity);
        tag.setTag("Slots", list);
    }

    public void read(NBTTagCompound tag) {
        paused = true;
        NBTTagList list = tag.getTagList("Slots", 10);
        for (int i = history.nextSetBit(0); i >= 0; i = history.nextSetBit(i + 1)) {
            slots[i].clear();
            slots[i].last = null;
        }
        history.clear();
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound data = list.getCompoundTagAt(i);
            if (!data.hasKey("Recipe") && !data.hasKey("Last")) continue;
            if (!data.hasKey("Index", 3)) continue;
            int index = data.getInteger("Index");
            if (!ensureSlot(index) || history.get(index)) continue;
            Slot s = slots[index];
            s.last = data.hasKey("Last") ? new ResourceLocation(data.getString("Last")) : null;
            history.set(index);
            if (!data.hasKey("Recipe")) {
                continue;
            }
            ResourceLocation recipeId = new ResourceLocation(data.getString("Recipe"));
            if (!driver.hasRecipe(recipeId)) {
                java.util.logging.Logger.getLogger(ExecutionSlotPool.class.getName())
                        .warning("Discarding missing recipe " + recipeId + " in slot " + s.index + " at "
                                + tile.getPos());
                s.last = null;
                history.clear(index);
                continue;
            }
            s.transition(SlotState.valueOf(data.getString("State")));
            s.recipe = recipeId;
            s.parallel = data.getInteger("Parallel");
            s.start = data.getLong("Start");
            s.duration = data.getLong("Duration");
            s.elapsed = data.getLong("Elapsed");
            if (s.parallel <= 0 || s.duration < 1 || s.elapsed < 0 || s.elapsed > s.duration) {
                throw new IllegalArgumentException("Invalid saved slot");
            }
            s.perTick = data.getBoolean("Cost");
            s.recipeEvent = data.getBoolean("RecipeEvent");
            s.factoryEvent = data.getBoolean("FactoryEvent");
            driver.restore(s.index, s.recipe, s.parallel, data);
        }
        growIfFull();
    }
}
