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
                if (tile.isFactoryMachine() && index < cores.size() && cores.get(index) != null) {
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

        private void clear() {
            if (active()) {
                driver.release(index);
            }
            state = SlotState.IDLE;
            recipe = null;
            cost = null;
            parallel = 0;
            start = duration = elapsed = resumed = 0;
            perTick = recipeEvent = factoryEvent = false;
        }
    }

    private final TileController tile;
    private final RecipeDriver driver;
    private final int baseCapacity;
    private Slot[] slots;
    private List<Slot> view;
    private boolean paused = true;
    private BlockingReason stalled = BlockingReason.NONE;
    private int searchFrom;

    public ExecutionSlotPool(TileController tile, RecipeDriver driver, int capacity) {
        this.tile = tile;
        this.driver = driver;
        this.baseCapacity = Math.max(1, capacity);
        slots = new Slot[this.baseCapacity];
        for (int i = 0; i < this.baseCapacity; i++) {
            slots[i] = new Slot(i);
        }
        view = Collections.unmodifiableList(Arrays.asList(slots));
    }

    public int baseCapacity() {
        return baseCapacity;
    }

    public void setExtraCapacity(int extra, MachineRuntimeScheduler scheduler) {
        int target = baseCapacity + Math.max(0, extra);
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
        if (slots.size() <= 1) {
            return Math.max(1, total);
        }
        if (even) {
            int count = 1, rank = 0;
            for (int i = 0; i < slots.size(); i++)
                if (i != target && slots.get(i).active()) {
                    count++;
                    if (i < target) rank++;
                }
            return Math.max(1, total / count + (rank < total % count ? 1 : 0));
        }
        for (int i = 0; i < slots.size(); i++) {
            Slot slot = slots.get(i);
            if (i != target && slot.active()) {
                total -= Math.max(0, slot.parallelism() - 1);
            }
            if (total <= 1) {
                return 1;
            }
        }
        return total;
    }

    public static int equalizedParallelCap(List<Slot> slots, int totalCap) {
        return availableParallelism(slots, totalCap, 0, true);
    }

    public int freeSlot() {
        for (Slot s : slots) {
            if (!s.active()) {
                return s.index;
            }
        }
        return -1;
    }

    public boolean has(SlotState state) {
        for (Slot slot : slots) {
            if (slot.state == state) {
                return true;
            }
        }
        return false;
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
        for (int i = start; i < slots.length; i++) {
            Slot slot = slots[i];
            if (slot.active()) {
                continue;
            }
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
        if (proposal.slotIndex >= slots.length || slots[proposal.slotIndex].active()) {
            return false;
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
        slot.start = slot.resumed = tick;
        slot.duration = proposal.durationTicks;
        slot.parallel = proposal.parallelism;
        if (proposal.timedWait()) {
            startTimedSlot(slot);
        } else {
            startActiveSlot(slot, proposal, cost);
        }
        driver.started(slot);
        tile.slotsChanged();
        return true;
    }

    private void startTimedSlot(Slot slot) {
        slot.state = SlotState.TIMED_WAIT;
    }

    private void startActiveSlot(Slot slot, RecipeDriver.Start proposal, TickCost cost) {
        slot.state = SlotState.ACTIVE_TICK;
        slot.cost = cost;
        slot.perTick = proposal.hasPerTickRequirement;
        slot.recipeEvent = proposal.hasRecipeTickEvent;
        slot.factoryEvent = proposal.hasFactoryRecipeTickEvent;
    }

    public void refreshEvents(MachineRuntimeScheduler scheduler) {
        for (Slot s : slots) {
            if (!s.active() || s.state == SlotState.OUTPUT_BLOCKED) {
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
            s.state = s.perTick || s.recipeEvent || s.factoryEvent || tile.monitorsHatches()
                    ? SlotState.ACTIVE_TICK
                    : SlotState.TIMED_WAIT;
        }
        if (scheduler != null) {
            rebind(scheduler);
        }
    }

    public void onModifiersChanged(ModifierLedger.ResolvedModifiers modifiers, MachineRuntimeScheduler scheduler) {
        for (Slot slot : slots) {
            if (!slot.active() || slot.completing || slot.state == SlotState.OUTPUT_BLOCKED) {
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
            if (elapsed >= duration && tile.canRun()) {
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
        boolean monitor = tile.monitorsHatches();
        boolean checked = false;
        for (Slot slot : slots) {
            if (slot.state != SlotState.ACTIVE_TICK || slot.start == tick) {
                continue;
            }
            if (monitor && !checked) {
                tile.hatches().running(tile.structure().definition.behavior);
                if (!tile.checkHatches()) {
                    break;
                }
                checked = true;
            }
            slot.skipProgress = false;
            if (slot.recipeEvent) {
                driver.beforeRecipeTick(slot);
            }
            if (!slot.skipProgress && slot.active() && slot.factoryEvent) {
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
            if (slot.recipeEvent) driver.afterRecipeTick(slot);
            if (slot.active() && slot.factoryEvent) driver.factoryTick(tile, slot, tick);
            if (slot.state == SlotState.ACTIVE_TICK && slot.elapsed >= slot.duration) {
                completeSlot(slot.index);
                // 槽位完成后可能填满消声仓或触发维护故障，下一槽位需重新检查
                checked = false;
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
        if (finished) {
            slot.clear();
        } else {
            slot.state = SlotState.OUTPUT_BLOCKED;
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
        for (Slot slot : slots) {
            if (slot.state == SlotState.OUTPUT_BLOCKED) {
                completeSlot(slot.index);
            }
        }
    }

    public void pause(boolean value) {
        if (paused == value) {
            return;
        }
        for (Slot s : slots) {
            if (!s.timedWait()) {
                continue;
            }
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
        for (Slot slot : slots) {
            slot.cost = null;
        }
    }

    public void rebind(MachineRuntimeScheduler scheduler) {
        boolean active = has(SlotState.ACTIVE_TICK);
        scheduler.restoreSlots(tile, active, -1, 0);
        for (Slot s : slots) {
            if (s.timedWait()) {
                scheduler.restoreSlots(tile, active, s.index, s.duration - s.elapsedTicks());
            }
            if (s.state == SlotState.ACTIVE_TICK && s.perTick) {
                s.cost = driver.bind(tile, s.recipe, s.index, s.parallel);
            }
        }
    }

    public void cancelAll(MachineRuntimeScheduler scheduler) {
        for (Slot s : slots) {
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
        for (Slot s : slots) {
            NBTTagCompound data = new NBTTagCompound();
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
        tag.setTag("Slots", list);
    }

    public void read(NBTTagCompound tag) {
        paused = true;
        NBTTagList list = tag.getTagList("Slots", 10);
        for (Slot s : slots) {
            s.clear();
            if (s.index >= list.tagCount()) {
                continue;
            }
            NBTTagCompound data = list.getCompoundTagAt(s.index);
            s.last = data.hasKey("Last") ? new ResourceLocation(data.getString("Last")) : null;
            if (!data.hasKey("Recipe")) {
                continue;
            }
            ResourceLocation recipeId = new ResourceLocation(data.getString("Recipe"));
            if (!driver.hasRecipe(recipeId)) {
                java.util.logging.Logger.getLogger(ExecutionSlotPool.class.getName())
                        .warning("Discarding missing recipe " + recipeId + " in slot " + s.index + " at "
                                + tile.getPos());
                s.last = null;
                continue;
            }
            s.state = SlotState.valueOf(data.getString("State"));
            if (s.timedWait() && tile.monitorsHatches()) {
                s.state = SlotState.ACTIVE_TICK;
            }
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
    }
}
