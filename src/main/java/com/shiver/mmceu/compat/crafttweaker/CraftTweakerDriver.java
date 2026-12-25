package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.api.event.InternalMachineEvent;
import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.recipe.*;
import com.shiver.mmceu.compat.crafttweaker.controller.*;
import com.shiver.mmceu.compat.crafttweaker.event.*;
import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.compat.crafttweaker.value.SmartInterfaceData;
import com.shiver.mmceu.compat.crafttweaker.upgrade.MachineUpgrade;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ReloadPolicy;
import com.shiver.mmceu.compat.crafttweaker.builder.MultiBlockModifierReplacement;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;

import static com.shiver.mmceu.api.event.MachineEventType.*;

/** One driver per tile. Script handlers run after search validation, never on worker threads. */
public final class CraftTweakerDriver extends CompiledRecipeDriver {
    private final CraftTweakerIRBridge bridge;
    private final ResourceLocation machine;
    private MachineController controller;
    private CompiledRecipeBook indexed;
    private ResourceTypeRegistry resources;
    private long[] checks;
    private boolean formed;
    private int structureModifiers;
    private long lastControlFingerprint = Long.MIN_VALUE;

    @Override public boolean onRegistryReloaded(RegistrySnapshot next, ReloadPolicy policy) {
        boolean keep = super.onRegistryReloaded(next, policy);
        indexed = null;
        checks = null;
        resources = null;
        if (controller != null && book() != null) controller.rebindUpgrades();
        return keep;
    }

    CraftTweakerDriver(CraftTweakerIRBridge bridge, CompiledRecipeBook book) {
        super(book);
        this.bridge = bridge;
        machine = book.machineId;
    }
    public MachineController controller() { return controller; }
    public MachineUpgrade upgrade(String name) { return bridge.upgrade(name); }
    public void smartInterfaceChanged(SmartInterfaceData data) {
        if (handles(null, SmartInterfaceUpdateEvent.class))
            bridge.post(SMART_INTERFACE_UPDATE, new SmartInterfaceUpdateEvent(controller, data.getPos(), data));
    }
    public ResourceLocation machineId() { return machine; }
    public ResourceTypeRegistry resources() {
        if (resources == null || indexed != book()) resources = book().resources();
        return resources;
    }
    @Override public void bound(TileController tile) {
        super.bound(tile);
        controller = new MachineController(tile, this);
        if (tile.ownerUuid() != null) controller.owner(tile.ownerUuid(), tile.ownerName());
    }
    public void refresh() {
        indexed = null;
        invalidateInventory();
        if (controller != null) controller.getController().refreshEvents();
    }
    void reset() { if (controller != null) controller.reset(); }

    @Override public boolean machineTickEvent() {
        return controller != null && bridge.hasMachineTickEvent(machine, controller.installed());
    }
    private boolean handles(ResourceLocation id, Class<?> type) {
        CompiledRecipe local = id == null || book() == null ? null : book().get(id);
        return local != null && local.callbacks.handles(type) || bridge.handles(machine, id, type, controller.installed());
    }
    @Override public boolean recipeEvents(ResourceLocation id) {
        return super.recipeEvents(id) || handles(id, RecipeTickEvent.class);
    }
    @Override public boolean factoryEvents(ResourceLocation id) {
        return super.factoryEvents(id) || handles(id, FactoryRecipeTickEvent.class);
    }

    @Override protected long[] extraCandidates(int slot) {
        if (indexed != book()) {
            indexed = book();
            resources = indexed.resources();
            checks = null;
            Map<String, RecipeModifier> adjustments = new LinkedHashMap<>();
            controller.collectAdjustments(adjustments);
            for (int i = 0; i < indexed.size(); i++) {
                if (adjustments.isEmpty() && !handles(indexed.at(i).id, RecipeCheckEvent.class)) continue;
                if (checks == null) checks = new long[(indexed.size() + 63) >>> 6];
                checks[i >>> 6] |= 1L << i;
            }
        }
        if (!controller.thread(slot).hasFactors()) return checks;
        long[] all = new long[(indexed.size() + 63) >>> 6];
        for (int i = 0; i < indexed.size(); i++) all[i >>> 6] |= 1L << i;
        return all;
    }

    @Override protected PreCheckHook preCheck(int index, CompiledRecipe recipe) {
        return context -> applyCheck(index, recipe, context);
    }

    private void applyCheck(int index, CompiledRecipe recipe, PreCheckContext context) {
        RecipeThread thread = controller.thread(index);
        Map<String, RecipeModifier> scoped = new LinkedHashMap<>();
        controller.collectAdjustments(scoped);
        thread.collect(scoped);
        if (handles(recipe.id, RecipeCheckEvent.class)) {
            int cap = Math.min(recipe.maxParallel, effectiveParallel(controller.getController()));
            ActiveMachineRecipe preview = new ActiveMachineRecipe(recipe.id, recipe.durationTicks, cap, context.groupId());
            controller.beginCheck(scoped);
            try {
                for (Phase phase : Phase.values()) {
                    RecipeCheckEvent event = new RecipeCheckEvent(controller, thread, preview, phase);
                    InternalMachineEvent result = bridge.post(RECIPE_CHECK, event);
                    if (result.cancelled()) {
                        context.cancel(result.failureReason() == null ? "script.cancelled" : result.failureReason());
                        return;
                    }
                }
                context.limitParallelism(Math.min(preview.getParallelism(), preview.getMaxParallelism()));
            } finally { controller.endCheck(); }
        }
        double durationAdd = 0;
        for (RecipeModifier modifier : scoped.values()) {
            if (modifier.multiplier()) {
                ModifierLedger.Factor f = modifier.factor(resources);
                context.multiply(resources.getByOrdinal(f.ordinal), f.input, f.output, f.duration);
            } else if (modifier.target.equals(new ResourceLocation("mmceu", "duration"))) {
                if (!modifier.chance) durationAdd += modifier.value;
            } else {
                context.adjust(resources.getById(modifier.target), "input".equalsIgnoreCase(modifier.io),
                        modifier.chance ? 0 : modifier.value,
                        modifier.chance && modifier.operation == 0 ? modifier.value : 0,
                        modifier.chance && modifier.operation == 1 ? modifier.value : 1);
            }
        }
        if (durationAdd != 0) {
            double time = Math.max(1, recipe.durationTicks + durationAdd) / recipe.durationTicks;
            context.multiply(resources.getByOrdinal(0), 1, 1, time);
        }
    }

    @Override public void structureChanged(boolean now) {
        int count = 0;
        lastControlFingerprint = Long.MIN_VALUE;
        if (now) {
            TileController tile = controller.getController();
            syncHatchControls(tile, true);
            for (MultiBlockModifierReplacement replacement : bridge.liveBuilders().modifiers(machine)) {
                if (!replacement.matches(tile)) continue;
                for (RecipeModifier modifier : replacement.modifiers)
                    controller.addModifier("mmceu:structure/" + count++, modifier);
            }
        }
        for (int i = count; i < structureModifiers; i++) controller.removeModifier("mmceu:structure/" + i);
        structureModifiers = count;
        if (now && !formed) bridge.post(STRUCTURE_FORMED, new MachineStructureFormedEvent(controller));
        else if (formed) bridge.post(now ? STRUCTURE_UPDATE : STRUCTURE_BROKEN, new MachineStructureUpdateEvent(controller));
        formed = now;
    }

    private static int effectiveParallel(TileController tile) {
        int base = tile.structure().definition.behavior.defaultParallelLimit;
        return tile.hatches().effectiveParallelLimit(base);
    }

    @Override public com.shiver.mmceu.api.machine.SearchProposal prepare(TileController tile, int slot,
            com.shiver.mmceu.api.machine.SearchVersionSnapshot versions, long tick) {
        syncHatchControls(tile, false);
        return super.prepare(tile, slot, versions, tick);
    }

    private void syncHatchControls(TileController tile, boolean force) {
        if (tile == null || tile.hatches() == null || controller == null) return;
        java.util.List<com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior> smarts = tile.hatches().smartInterfaces();
        java.util.List<com.shiver.mmceu.hatch.TileHatch> smartTiles = tile.hatches().smartInterfaceTiles();
        java.util.List<com.shiver.mmceu.hatch.behavior.UpgradeBehavior> buses = tile.hatches().upgradeBuses();
        if (smarts.isEmpty() && buses.isEmpty()) return;

        long fp = tile.hatches().routingVersion() * 31L;
        for (com.shiver.mmceu.hatch.TileHatch st : smartTiles) fp = fp * 31L + st.getRevision();
        for (com.shiver.mmceu.hatch.behavior.UpgradeBehavior bus : buses) fp = fp * 31L + bus.handler().getRevision();
        if (!force && fp == lastControlFingerprint) return;
        lastControlFingerprint = fp;

        // Sync Smart Interface hatches into MachineController smart data map.
        for (int i = 0; i < smarts.size(); i++) {
            com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior behavior = smarts.get(i);
            String typeKey = behavior.typeKey();
            if (typeKey == null || typeKey.isEmpty()) continue;
            net.minecraft.util.math.BlockPos hPos = smartTiles.get(i).getPos();
            SmartInterfaceData existing = controller.getSmartInterfaceData(typeKey);
            if (existing == null || Math.abs(existing.getValue() - behavior.value()) > 1e-4f) {
                controller.update(new SmartInterfaceData(hPos, tile.machineId(), typeKey, behavior.value()));
            }
        }
        // Sync Upgrade Bus items into MachineController installed upgrades when upgrade buses are attached.
        if (!buses.isEmpty()) {
            java.util.List<MachineUpgrade> found = new java.util.ArrayList<>();
            for (com.shiver.mmceu.hatch.behavior.UpgradeBehavior bus : buses) {
                com.shiver.mmceu.hatch.storage.FlatItemStorage inv = bus.handler();
                for (int s = 0; s < inv.getSlots(); s++) {
                    net.minecraft.item.ItemStack stack = inv.getStackInSlot(s);
                    if (stack.isEmpty()) continue;
                    for (MachineUpgrade upg : bridge.itemUpgrades(stack)) {
                        if (upg.getType().accepts(tile.machineId())) found.add(upg);
                    }
                }
            }
            if (!found.isEmpty() || !controller.installed().isEmpty()) {
                controller.syncBusUpgrades(found);
            }
        }
    }
    @Override public void machineTick(TileController tile, long tick) {
        syncHatchControls(tile, false);
        bridge.post(MACHINE_TICK, new MachineTickEvent(controller, Phase.START));
        bridge.post(MACHINE_TICK, new MachineTickEvent(controller, Phase.END));
    }
    @Override public void started(ExecutionSlotView slot) {
        super.started(slot);
        RecipeThread thread = controller.thread(slot.slotIndex());
        RecipeExecution execution = execution(slot.slotIndex());
        thread.started(Math.min(execution.recipe.maxParallel, effectiveParallel(controller.getController())),
                execution.group);
        bridge.post(RECIPE_START, new RecipeStartEvent(controller, thread));
        if (thread instanceof FactoryRecipeThread)
            bridge.post(FACTORY_RECIPE_START, new FactoryRecipeStartEvent((FactoryRecipeThread) thread, controller));
    }
    @Override public void recipeTick(TileController tile, ExecutionSlotView slot, long tick) {
        super.recipeTick(tile, slot, tick);
        if (!slot.active()
                || (slot instanceof com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot s && s.isProgressPrevented())) {
            return;
        }
        RecipeThread thread = controller.thread(slot.slotIndex());
        for (Phase phase : Phase.values()) {
            RecipeTickEvent event = new RecipeTickEvent(controller, thread, phase);
            if (bridge.post(RECIPE_TICK, event).cancelled()) {
                thread.slot().preventProgress();
                thread.setStatusInfo(event.getFailureReason());
                if (event.isFailure()) failure(thread, event.getFailureReason(), event.isDestructRecipe());
                break;
            }
        }
    }
    @Override public void factoryTick(TileController tile, ExecutionSlotView slot, long tick) {
        RecipeThread thread = controller.thread(slot.slotIndex());
        if (!(thread instanceof FactoryRecipeThread)) return;
        for (Phase phase : Phase.values()) {
            FactoryRecipeTickEvent event = new FactoryRecipeTickEvent((FactoryRecipeThread) thread, controller, phase);
            if (bridge.post(FACTORY_RECIPE_TICK, event).cancelled()) {
                thread.slot().preventProgress();
                thread.setStatusInfo(event.getFailureReason());
                if (event.isFailure()) failure(thread, event.getFailureReason(), event.isDestructRecipe());
                break;
            }
        }
    }
    @Override public void stalled(ExecutionSlotView slot, String reason) {
        failure(controller.thread(slot.slotIndex()), reason, false);
    }
    private void failure(RecipeThread thread, String reason, boolean destruct) {
        RecipeFailureEvent event = new RecipeFailureEvent(controller, thread, reason, destruct);
        bridge.post(RECIPE_FAILURE, event);
        destruct = event.isDestructRecipe();
        if (thread instanceof FactoryRecipeThread) {
            FactoryRecipeFailureEvent factory = new FactoryRecipeFailureEvent((FactoryRecipeThread) thread, controller, reason, destruct);
            bridge.post(FACTORY_RECIPE_FAILURE, factory);
            destruct = factory.isDestructRecipe();
        }
        if (destruct) thread.slot().abort();
    }
    @Override public boolean finish(TileController tile, ExecutionSlotView slot) {
        if (!super.finish(tile, slot)) return false;
        RecipeThread thread = controller.thread(slot.slotIndex());
        bridge.post(RECIPE_FINISH, new RecipeFinishEvent(controller, thread));
        if (thread instanceof FactoryRecipeThread)
            bridge.post(FACTORY_RECIPE_FINISH, new FactoryRecipeFinishEvent((FactoryRecipeThread) thread, controller));
        return true;
    }
    @Override public void release(int slot) {
        controller.thread(slot).released();
        super.release(slot);
    }
    @Override public void saveController(NBTTagCompound tag) { controller.write(tag); }
    @Override public void restoreController(NBTTagCompound tag) { controller.read(tag); }
    @Override public void restored() { refresh(); }
    @Override public void save(int index, NBTTagCompound tag) {
        super.save(index, tag);
        ActiveMachineRecipe active = controller.thread(index).getActiveRecipe();
        tag.setTag("ScriptData", active.getDataCompound().copy());
        tag.setLong("ScriptGroup", active.getGroupId());
    }
    @Override public void restore(int index, ResourceLocation recipe, int parallel, NBTTagCompound tag) {
        super.restore(index, recipe, parallel, tag);
        RecipeThread thread = controller.thread(index);
        thread.started(execution(index).recipe.maxParallel, tag.getLong("ScriptGroup"));
        thread.getActiveRecipe().restoreData(tag.getCompoundTag("ScriptData"));
    }
}
