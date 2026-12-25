package com.shiver.mmceu.machine;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.machine.ExecutionPreview;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost;
import com.shiver.mmceu.machine.component.ModifierLedger.Factor;
import net.minecraft.util.ResourceLocation;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.concurrent.Callable;

/** Per-controller strategy. Only search.call() runs on a worker, with detached inputs. */
public interface RecipeDriver {
    default void bound(TileController tile) {}
    default void structureChanged(boolean formed) {}
    default java.util.List<net.minecraft.item.ItemStack> dynamicOutputs(int slot) { return java.util.Collections.emptyList(); }
    default long energyPerTick(int slot, boolean input) { return 0; }
    default java.util.List<ExecutionPreview> outputPreview(int slot) { return java.util.Collections.emptyList(); }
    default void started(ExecutionSlotView slot) {}
    default void stalled(ExecutionSlotView slot, String reason) {}
    default boolean recipeEvents(ResourceLocation recipe) { return false; }
    default boolean factoryEvents(ResourceLocation recipe) { return false; }
    default void saveController(NBTTagCompound tag) {}
    default void restoreController(NBTTagCompound tag) {}
    default void restored() {}
    default boolean usesBook(com.shiver.mmceu.recipe.CompiledRecipeBook book) { return false; }
    default boolean onRegistryReloaded(com.shiver.mmceu.core.registry.RegistrySnapshot next,
                                       com.shiver.mmceu.core.registry.ReloadPolicy policy) {
        invalidateInventory();
        return false;
    }
    default long registryVersion() { return 0; }
    default boolean machineTickEvent() { return false; }
    default void machineTick(TileController tile, long tick) {}
    default void beforeRecipeTick(ExecutionSlotView slot) {}
    default void beforeFactoryTick(ExecutionSlotView slot) {}
    default long recalculate(ExecutionSlotView slot, com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers modifiers) {
        return slot.durationTicks();
    }
    default void controlsChanged(TileController tile) {}
    default void progressChanged(ExecutionSlotView slot) {}
    default void recipeTick(TileController tile, ExecutionSlotView slot, long tick) {}
    default void factoryTick(TileController tile, ExecutionSlotView slot, long tick) {}
    @Nullable default Factor modifier(FunctionalSlot slot, Object tile) { return null; }
    /** Stable for this controller's lifetime. Unassigned slots accept dynamic recipes. */
    @Nullable default ResourceLocation presetRecipe(int slot) { return null; }

    /** Snapshot non-thread-safe resources here on the main thread. Null means no suitable input. */
    @Nullable SearchProposal prepare(TileController tile, int slot, SearchVersionSnapshot versions, long tick);
    Callable<CommitProposal> search(SearchProposal input);
    @Nullable default CommitProposal resolve(TileController tile, CommitProposal result) { return result; }
    default void save(int slot, NBTTagCompound tag) {}
    default void restore(int slot, ResourceLocation recipe, int parallelism, NBTTagCompound tag) {}
    default void release(int slot) {}
    default void invalidateInventory() {}
    default TickCost bindStart(TileController tile, Start proposal) {
        return bind(tile, proposal.recipe, proposal.slotIndex, proposal.parallelism);
    }
    /** Commit startup inputs atomically. */
    boolean commit(TileController tile, Start proposal);
    /** Resolve cost handles at startup and after restore or hot replacement. Null stalls the slot. */
    default TickCost bind(TileController tile, ResourceLocation recipe, int slot, int parallelism) { return null; }
    /** False keeps the completed slot blocked until an output wakeup. */
    boolean finish(TileController tile, ExecutionSlotView slot);

    class Start extends CommitProposal {
        public final ResourceLocation recipe;
        public final int parallelism;
        public Start(SearchVersionSnapshot versions, int slot, long duration, ResourceLocation recipe,
                     int parallelism, boolean tickCost, boolean recipeEvent, boolean factoryEvent) {
            super(versions, slot, duration, tickCost, recipeEvent, factoryEvent);
            this.recipe = Objects.requireNonNull(recipe);
            if (parallelism <= 0) throw new IllegalArgumentException("Invalid parallelism");
            this.parallelism = parallelism;
        }
    }
}
