package com.shiver.mmceu.compat.crafttweaker;

import static com.shiver.mmceu.api.event.MachineEventType.*;

import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.compat.crafttweaker.controller.*;
import com.shiver.mmceu.compat.crafttweaker.event.*;
import com.shiver.mmceu.compat.crafttweaker.upgrade.BusUpgrades;
import com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade;
import com.shiver.mmceu.compat.crafttweaker.upgrade.SimpleDynamicMachineUpgrade;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.compat.crafttweaker.value.SmartInterfaceData;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ReloadPolicy;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.*;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public final class CraftTweakerDriver extends CompiledRecipeDriver {
    private final CraftTweakerIRBridge bridge;
    private final ResourceLocation machine;
    private MachineController controller;
    private CompiledRecipeBook indexed;
    private ResourceTypeRegistry resources;
    private long[] checks;
    private boolean postChecks;
    private boolean localChecks;
    private long[] allCandidates;
    private final Map<String, RecipeModifier> checkModifiers = new LinkedHashMap<>();
    private boolean checking;

    private Map<String, RecipeModifier> acquireModifiers() {
        if (checking) return new LinkedHashMap<>();
        checking = true;
        return checkModifiers;
    }

    private void releaseModifiers(Map<String, RecipeModifier> modifiers) {
        if (modifiers == checkModifiers) {
            modifiers.clear();
            checking = false;
        }
    }

    private boolean formed, hadUpgradeBus;
    private long lastControlFingerprint = Long.MIN_VALUE;

    @Override
    public boolean onRegistryReloaded(RegistrySnapshot next, ReloadPolicy policy) {
        boolean keep = super.onRegistryReloaded(next, policy);
        indexed = null;
        checks = null;
        resources = null;
        if (controller != null && book() != null) {
            controller.rebindUpgrades();
            syncHatchControls(controller.getController(), true);
        }
        return keep;
    }

    CraftTweakerDriver(CraftTweakerIRBridge bridge, CompiledRecipeBook book) {
        super(book);
        this.bridge = bridge;
        machine = book.machineId;
    }

    public MachineController controller() {
        return controller;
    }

    public MachineUpgrade upgrade(String name) {
        return bridge.upgrade(name);
    }

    public void smartInterfaceChanged(SmartInterfaceData data) {
        if (handles(null, SmartInterfaceUpdateEvent.class)) {
            bridge.post(SMART_INTERFACE_UPDATE, new SmartInterfaceUpdateEvent(controller, data.getPos(), data));
        }
    }

    public ResourceLocation machineId() {
        return machine;
    }

    public ResourceTypeRegistry resources() {
        if (resources == null || indexed != book()) {
            resources = book().resources();
        }
        return resources;
    }

    @Override
    public void bound(TileController tile) {
        super.bound(tile);
        controller = new MachineController(tile, this);
        if (tile.ownerUuid() != null) {
            controller.owner(tile.ownerUuid(), tile.ownerName());
        }
    }

    public void refresh() {
        indexed = null;
        invalidateInventory();
        if (controller != null) {
            controller.getController().refreshEvents();
        }
    }

    void reset() {
        if (controller != null) {
            controller.reset();
        }
    }

    @Override
    public boolean machineTickEvent() {
        return controller != null && bridge.hasMachineTickEvent(machine, controller.installed());
    }

    private boolean handles(ResourceLocation id, Class<?> type) {
        CompiledRecipe local = id == null || book() == null ? null : book().get(id);
        return local != null && local.callbacks.handles(type)
                || bridge.handles(machine, id, type, controller.installed());
    }

    @Override
    public boolean recipeEvents(ResourceLocation id) {
        return super.recipeEvents(id) || handles(id, RecipeTickEvent.class);
    }

    @Override
    public boolean factoryEvents(ResourceLocation id) {
        return super.factoryEvents(id) || handles(id, FactoryRecipeTickEvent.class);
    }

    @Override
    protected long[] extraCandidates(int slot) {
        if (indexed != book()) {
            indexed = book();
            resources = indexed.resources();
            checks = null;
            allCandidates = null;
            postChecks = false;
            localChecks = true;
            for (MachineUpgrade upgrade : controller.installed()) {
                if (upgrade instanceof SimpleDynamicMachineUpgrade) {
                    localChecks = false;
                    break;
                }
            }
            for (int i = 0; i < indexed.size(); i++) {
                CompiledRecipe recipe = indexed.at(i);
                // A solved-only veto cannot waive a missing ingredient. Global and upgrade
                // listeners are still allowed to change inputs before the solver runs.
                boolean external = bridge.handles(machine, recipe.id, RecipeCheckEvent.class, controller.installed());
                if (external) localChecks = false;
                postChecks |= external || recipe.callbacks.handlesEnd(RecipeCheckEvent.class);
                if (!external && !recipe.callbacks.handlesStart(RecipeCheckEvent.class)) continue;
                if (checks == null) {
                    checks = new long[(indexed.size() + 63) >>> 6];
                }
                checks[i >>> 6] |= 1L << i;
            }
        }
        if (!controller.thread(slot).hasFactors()) {
            return checks;
        }
        if (allCandidates == null) {
            allCandidates = new long[(indexed.size() + 63) >>> 6];
            for (int i = 0; i < indexed.size(); i++) {
                allCandidates[i >>> 6] |= 1L << i;
            }
        }
        return allCandidates;
    }

    @Override
    protected boolean hasPostChecks() {
        return postChecks;
    }

    @Override
    protected PreCheckHook preCheck(int index, CompiledRecipe recipe) {
        return context -> applyCheck(index, recipe, context);
    }

    private boolean onlyLocalChecks() {
        return localChecks && indexed == book();
    }

    private boolean fireCheck(CompiledRecipe recipe, RecipeCheckEvent event) {
        if (!onlyLocalChecks()) return bridge.post(RECIPE_CHECK, event).cancelled();
        recipe.callbacks.post(event, event::isCanceled);
        return event.isCanceled() || event.isFailure();
    }

    private void applyCheck(int index, CompiledRecipe recipe, PreCheckContext context) {
        RecipeThread thread = controller.thread(index);
        boolean handlesCheck = onlyLocalChecks()
                ? recipe.callbacks.handlesStart(RecipeCheckEvent.class)
                : handles(recipe.id, RecipeCheckEvent.class);
        if (!handlesCheck && !thread.hasFactors()) return;
        Map<String, RecipeModifier> scoped = acquireModifiers();
        try {
            if (thread.hasFactors()) thread.collect(scoped);
            if (handlesCheck) {
                int cap = recipe.calculateEffectiveMaxParallelism(
                        availableParallelism(controller.getController(), index));
                ActiveMachineRecipe preview =
                        new ActiveMachineRecipe(recipe.id, recipe.durationTicks, cap, context.groupId());
                NBTTagCompound initial = recipe.initialData();
                if (initial != null) preview.restoreData(initial);
                controller.beginCheck(scoped);
                try {
                    RecipeCheckEvent event = new RecipeCheckEvent(controller, thread, preview, Phase.START);
                    if (fireCheck(recipe, event)) {
                        context.cancel(
                                event.getFailureReason() == null ? "script.cancelled" : event.getFailureReason());
                        return;
                    }
                    NBTTagCompound data = preview.checkData();
                    if (data != null) context.recipeData(data);
                    else if (recipe.hasPreCheckMutator) context.recipeData(new NBTTagCompound());
                    context.limitParallelism(Math.min(preview.getParallelism(), preview.getMaxParallelism()));
                } finally {
                    controller.endCheck();
                }
            }
            if (scoped.isEmpty()) return;
            for (RecipeModifier modifier : scoped.values()) {
                if (modifier.multiplier()) {
                    ModifierLedger.Factor f = modifier.factor(resources);
                    context.multiply(resources.getByOrdinal(f.ordinal), f.input, f.output, f.duration);
                } else if (modifier.target.equals(new ResourceLocation("mmceu", "duration"))) {
                    if (!modifier.chance) {
                        context.addDuration(modifier.value);
                    }
                } else {
                    context.adjust(
                            resources.getById(modifier.target),
                            "input".equalsIgnoreCase(modifier.io),
                            modifier.chance ? 0 : modifier.value,
                            modifier.chance && modifier.operation == 0 ? modifier.value : 0,
                            modifier.chance && modifier.operation == 1 ? modifier.value : 1);
                }
            }
        } finally {
            releaseModifiers(scoped);
        }
    }

    private ActiveMachineRecipe preview(ResourceLocation id, long duration, int parallel, int limit, int group) {
        ActiveMachineRecipe active =
                new ActiveMachineRecipe(id, (int) Math.min(Integer.MAX_VALUE, duration), parallel, group);
        active.setMaxParallelism(limit);
        return active;
    }

    @Override
    protected boolean postCheck(int slot, ParallelRecipeSolver.Match match) {
        if (onlyLocalChecks()
                ? !match.recipe.callbacks.handlesEnd(RecipeCheckEvent.class)
                : !handles(match.recipe.id, RecipeCheckEvent.class)) {
            return true;
        }
        ActiveMachineRecipe active =
                preview(match.recipe.id, match.duration, match.parallel, match.parallelLimit, match.group);
        Map<String, RecipeModifier> scoped = acquireModifiers();
        controller.beginCheck(scoped);
        try {
            NBTTagCompound initial = match.recipeData();
            if (initial != null) active.restoreData(initial);
            RecipeCheckEvent event = new RecipeCheckEvent(controller, controller.thread(slot), active, Phase.END);
            if (fireCheck(match.recipe, event)) {
                match.fail(event.getFailureReason());
                return false;
            }
            NBTTagCompound data = active.checkData();
            if (data != null) match.recipeData(data);
            return true;
        } finally {
            controller.endCheck();
            releaseModifiers(scoped);
        }
    }

    @Override
    protected ResultChance chance(int slot, RecipeExecution batch, boolean input) {
        if (!handles(batch.recipe.id, ResultChanceCreateEvent.class)) {
            return null;
        }
        RecipeThread thread = controller.thread(slot);
        ActiveMachineRecipe active = input
                ? preview(batch.recipe.id, batch.duration, batch.parallel, batch.parallelLimit, batch.group)
                : thread.getActiveRecipe();
        NBTTagCompound data = input ? batch.recipeData() : null;
        if (data != null) {
            active.restoreData(data);
        }
        ResultChanceCreateEvent event = new ResultChanceCreateEvent(
                controller,
                thread,
                active,
                new ResultChance(
                        java.util.concurrent.ThreadLocalRandom.current().nextLong()),
                input ? Phase.START : Phase.END);
        bridge.post(RESULT_CHANCE_CREATE, event);
        return event.getResultChance();
    }

    @Override
    public void structureChanged(boolean now) {
        super.structureChanged(now);
        lastControlFingerprint = Long.MIN_VALUE;
        if (now) {
            syncHatchControls(controller.getController(), true);
        }
        if (now && !formed && handles(null, MachineStructureFormedEvent.class)) {
            bridge.post(STRUCTURE_FORMED, new MachineStructureFormedEvent(controller));
        } else if (formed && handles(null, MachineStructureUpdateEvent.class)) {
            bridge.post(now ? STRUCTURE_UPDATE : STRUCTURE_BROKEN, new MachineStructureUpdateEvent(controller));
        }
        formed = now;
    }

    @Override
    public com.shiver.mmceu.api.machine.SearchProposal prepare(
            TileController tile, int slot, com.shiver.mmceu.api.machine.SearchVersionSnapshot versions, long tick) {
        syncHatchControls(tile, false);
        return super.prepare(tile, slot, versions, tick);
    }

    private void syncHatchControls(TileController tile, boolean force) {
        if (tile == null || tile.hatches() == null || controller == null) {
            return;
        }
        java.util.List<com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior> smarts =
                tile.hatches().smartInterfaces();
        java.util.List<com.shiver.mmceu.hatch.TileHatch> smartTiles =
                tile.hatches().smartInterfaceTiles();
        java.util.List<com.shiver.mmceu.hatch.behavior.UpgradeBehavior> buses =
                tile.hatches().upgradeBuses();
        if (force && buses.isEmpty() && hadUpgradeBus) {
            controller.syncBusUpgrades(java.util.Collections.emptyList());
        }
        hadUpgradeBus = !buses.isEmpty();
        if (smarts.isEmpty() && buses.isEmpty()) {
            return;
        }

        long fp = tile.hatches().routingVersion() * 31L;
        for (com.shiver.mmceu.hatch.TileHatch st : smartTiles) {
            fp = fp * 31L + st.getRevision();
        }
        for (com.shiver.mmceu.hatch.behavior.UpgradeBehavior bus : buses) {
            fp = fp * 31L + bus.handler().getRevision();
        }
        if (!force && fp == lastControlFingerprint) {
            return;
        }
        lastControlFingerprint = fp;

        for (int i = 0; i < smarts.size(); i++) {
            com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior behavior = smarts.get(i);
            String typeKey = behavior.typeKey();
            if (typeKey == null || typeKey.isEmpty()) {
                continue;
            }
            net.minecraft.util.math.BlockPos hPos = smartTiles.get(i).getPos();
            SmartInterfaceData existing = controller.getSmartInterfaceData(typeKey);
            if (existing == null || Math.abs(existing.getValue() - behavior.value()) > 1e-4f) {
                controller.update(new SmartInterfaceData(hPos, tile.machineId(), typeKey, behavior.value()));
            }
        }
        if (!buses.isEmpty()) {
            java.util.List<MachineUpgrade> found = BusUpgrades.collect(bridge, tile.machineId(), buses);
            if (!found.isEmpty() || !controller.installed().isEmpty()) {
                controller.syncBusUpgrades(found);
            }
        }
    }

    @Override
    public void controlsChanged(TileController tile) {
        syncHatchControls(tile, false);
    }

    @Override
    public void machineTick(TileController tile, long tick) {
        syncHatchControls(tile, false);
        bridge.post(MACHINE_TICK, new MachineTickEvent(controller, Phase.START));
        bridge.post(MACHINE_TICK, new MachineTickEvent(controller, Phase.END));
    }

    @Override
    protected void onStarted(ExecutionSlotView slot, RecipeExecution execution) {
        RecipeThread thread = controller.thread(slot.slotIndex());
        thread.started(execution.parallelLimit, execution.group);
        NBTTagCompound data = execution.recipeData();
        if (data != null) {
            thread.getActiveRecipe().restoreData(data);
        }
        controller.duringStart(thread, () -> {
            if (!(thread instanceof FactoryRecipeThread) && handles(slot.recipeId(), RecipeStartEvent.class)) {
                bridge.post(RECIPE_START, new RecipeStartEvent(controller, thread));
            }
            if (thread instanceof FactoryRecipeThread && handles(slot.recipeId(), FactoryRecipeStartEvent.class)) {
                bridge.post(
                        FACTORY_RECIPE_START, new FactoryRecipeStartEvent((FactoryRecipeThread) thread, controller));
            }
            execution.prepareDynamicOutputs();
        });
    }

    @Override
    public void beforeRecipeTick(ExecutionSlotView slot) {
        if (!controller.getController().isFactoryMachine()) recipePhase(slot, Phase.START);
    }

    @Override
    public void beforeFactoryTick(ExecutionSlotView slot) {
        factoryPhase(slot, Phase.START);
    }

    @Override
    public void afterRecipeTick(ExecutionSlotView slot) {
        if (!controller.getController().isFactoryMachine()) recipePhase(slot, Phase.END);
    }

    @Override
    public void factoryTick(TileController tile, ExecutionSlotView slot, long tick) {
        factoryPhase(slot, Phase.END);
    }

    private void recipePhase(ExecutionSlotView slot, Phase phase) {
        if (!handles(slot.recipeId(), RecipeTickEvent.class)) {
            return;
        }
        RecipeThread thread = controller.thread(slot.slotIndex());
        RecipeTickEvent event = new RecipeTickEvent(controller, thread, phase);
        if (bridge.post(RECIPE_TICK, event).cancelled()) {
            thread.slot().preventProgress();
            thread.setStatusInfo(event.getFailureReason());
            if (event.isFailure()) {
                failure(thread, event.getFailureReason(), event.isDestructRecipe());
            }
        }
    }

    private void factoryPhase(ExecutionSlotView slot, Phase phase) {
        if (!handles(slot.recipeId(), FactoryRecipeTickEvent.class)) {
            return;
        }
        if (!(controller.thread(slot.slotIndex()) instanceof FactoryRecipeThread thread)) {
            return;
        }
        FactoryRecipeTickEvent event = new FactoryRecipeTickEvent(thread, controller, phase);
        if (bridge.post(FACTORY_RECIPE_TICK, event).cancelled()) {
            thread.slot().preventProgress();
            thread.setStatusInfo(event.getFailureReason());
            if (event.isFailure()) {
                failure(thread, event.getFailureReason(), event.isDestructRecipe());
            }
        }
    }

    @Override
    public void stalled(ExecutionSlotView slot, String reason) {
        failure(controller.thread(slot.slotIndex()), reason, false);
    }

    private void failure(RecipeThread thread, String reason, boolean destruct) {
        ResourceLocation id = thread.slot().recipeId();
        if (!(thread instanceof FactoryRecipeThread) && handles(id, RecipeFailureEvent.class)) {
            RecipeFailureEvent event = new RecipeFailureEvent(controller, thread, reason, destruct);
            bridge.post(RECIPE_FAILURE, event);
            destruct = event.isDestructRecipe();
        }
        if (thread instanceof FactoryRecipeThread && handles(id, FactoryRecipeFailureEvent.class)) {
            FactoryRecipeFailureEvent factory =
                    new FactoryRecipeFailureEvent((FactoryRecipeThread) thread, controller, reason, destruct);
            bridge.post(FACTORY_RECIPE_FAILURE, factory);
            destruct = factory.isDestructRecipe();
        }
        if (destruct) {
            thread.slot().abort();
        }
    }

    @Override
    public boolean finish(TileController tile, ExecutionSlotView slot) {
        if (!super.finish(tile, slot)) {
            return false;
        }
        RecipeThread thread = controller.thread(slot.slotIndex());
        if (!(thread instanceof FactoryRecipeThread) && handles(slot.recipeId(), RecipeFinishEvent.class)) {
            bridge.post(RECIPE_FINISH, new RecipeFinishEvent(controller, thread));
        }
        if (thread instanceof FactoryRecipeThread && handles(slot.recipeId(), FactoryRecipeFinishEvent.class)) {
            bridge.post(FACTORY_RECIPE_FINISH, new FactoryRecipeFinishEvent((FactoryRecipeThread) thread, controller));
        }
        return true;
    }

    @Override
    public void release(int slot) {
        controller.thread(slot).released();
        super.release(slot);
    }

    @Override
    public void saveController(NBTTagCompound tag) {
        controller.write(tag);
    }

    @Override
    public void restoreController(NBTTagCompound tag) {
        controller.read(tag);
    }

    @Override
    public void restored() {
        refresh();
    }

    @Override
    public void save(int index, NBTTagCompound tag) {
        super.save(index, tag);
        ActiveMachineRecipe active = controller.thread(index).getActiveRecipe();
        tag.setTag("ScriptData", active.getDataCompound().copy());
        tag.setLong("ScriptGroup", active.getGroupId());
    }

    @Override
    public void restore(int index, ResourceLocation recipe, int parallel, NBTTagCompound tag) {
        super.restore(index, recipe, parallel, tag);
        RecipeThread thread = controller.thread(index);
        thread.started(execution(index).parallelLimit, tag.getLong("ScriptGroup"));
        thread.getActiveRecipe().restoreData(tag.getCompoundTag("ScriptData"));
    }
}
