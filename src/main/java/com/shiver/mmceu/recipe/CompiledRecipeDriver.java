package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.machine.RecipeDriver;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import com.shiver.mmceu.structure.MachineBehaviorSpec;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Function;

/** One instance per controller. Only frozen input balances and the book cross the worker boundary. */
public class CompiledRecipeDriver implements RecipeDriver {
    private final CompiledRecipeBook book;
    private final Function<TileController, ConditionContext> environment;
    private final Map<Integer, RecipeExecution> running = new HashMap<>();
    private final Map<Integer, CompiledRecipeBook.Cache> caches = new HashMap<>();
    private RecipeInventory inventory;

    public CompiledRecipeDriver(CompiledRecipeBook book) {
        this(book, tile -> new ConditionContext() {
            @Override public int dimension() { return tile.getWorld() == null ? 0 : tile.getWorld().provider.getDimension(); }
            @Override public ResourceLocation biome() {
                return tile.getWorld() == null ? null : tile.getWorld().getBiome(tile.getPos()).getRegistryName();
            }
            @Override public long worldTime() { return tile.getWorld() == null ? tile.currentTick() : tile.getWorld().getWorldTime(); }
            @Override public int altitude() { return tile.getPos().getY(); }
            @Override public boolean raining() { return tile.getWorld() != null && tile.getWorld().isRaining(); }
            @Override public boolean thundering() { return tile.getWorld() != null && tile.getWorld().isThundering(); }
        });
    }

    public CompiledRecipeDriver(CompiledRecipeBook book, Function<TileController, ConditionContext> environment) {
        this.book = Objects.requireNonNull(book);
        this.environment = Objects.requireNonNull(environment);
    }

    private RecipeInventory inventory(TileController tile) {
        if (inventory == null) inventory = RecipeInventory.from(book.registry, tile.hatches());
        return inventory;
    }

    @Override public void invalidateInventory() {
        inventory = null;
        caches.clear();
    }

    private RecipeQuery query(TileController tile) {
        MachineBehaviorSpec spec = tile.structure().definition.behavior;
        return new RecipeQuery(inventory(tile), tile.mode(), tile.modeVersion(), tile.modifiers().resolved(),
                spec.defaultParallelLimit, spec.ignoreOutputOverflow, environment.apply(tile));
    }

    private static final class Input extends SearchProposal {
        final ResourceLedgerView<?, ?>[][] groups;
        final ResolvedModifiers modifiers;
        final int mode, cap, slot;
        final CompiledRecipe cached;
        Input(SearchVersionSnapshot versions, RecipeQuery q, int slot, CompiledRecipe cached) {
            super(versions);
            this.slot = slot;
            mode = q.mode;
            cap = q.cap;
            modifiers = q.modifiers;
            this.cached = cached;
            groups = cached == null ? q.inventory.snapshot() : null;
        }
    }

    private static final class Pending extends CommitProposal {
        final long[][] candidates;
        Pending(Input input, long[][] candidates) {
            super(input.versions, input.slot, 1, false, false, false);
            this.candidates = candidates;
        }
    }

    private static final class Launch extends Start {
        final RecipeExecution execution;
        Launch(Pending pending, Match match) {
            super(pending.versions, pending.slotIndex, match.duration, match.recipe.id, match.parallel,
                    match.recipe.hasPerTickRequirement, match.recipe.recipeTick, match.recipe.factoryTick);
            execution = match.execution();
        }
    }

    @Override public SearchProposal prepare(TileController tile, int slot, SearchVersionSnapshot versions, long tick) {
        if (!tile.machineId().equals(book.machineId)) return null;
        RecipeQuery q = query(tile);
        q.inventory.refresh();
        CompiledRecipeBook.Cache cache = caches.computeIfAbsent(slot, i -> new CompiledRecipeBook.Cache());
        CompiledRecipe cached = book.cached(q, cache);
        if (cached == null && !book.dynamic(q.mode) && cache.valid(book, q)) return null;
        return new Input(versions, q, slot, cached);
    }

    @Override public Callable<CommitProposal> search(SearchProposal proposal) {
        Input input = (Input) proposal;
        CompiledRecipeBook index = book;
        return () -> new Pending(input, input.cached != null ? null
                : index.shortlist(input.groups, input.mode, input.modifiers, input.cap));
    }

    @Override public CommitProposal resolve(TileController tile, CommitProposal result) {
        Pending pending = (Pending) result;
        RecipeQuery q = query(tile);
        CompiledRecipeBook.Cache cache = caches.get(result.slotIndex);
        Match match = pending.candidates == null ? book.find(q, cache) : book.choose(q, pending.candidates);
        if (!book.dynamic(q.mode)) cache.record(book, q, match);
        return match == null ? null : new Launch(pending, match);
    }

    @Override public TickCost bindStart(TileController tile, Start proposal) {
        return ((Launch) proposal).execution.bind(inventory(tile));
    }
    @Override public boolean commit(TileController tile, Start proposal) {
        RecipeExecution execution = ((Launch) proposal).execution;
        if (!execution.start()) return false;
        running.put(proposal.slotIndex, execution);
        return true;
    }
    @Override public TickCost bind(TileController tile, ResourceLocation recipe, int slot, int parallelism) {
        return running.get(slot).bind(inventory(tile));
    }
    @Override public boolean finish(TileController tile, ExecutionSlotView slot) {
        return running.get(slot.slotIndex()).finish(inventory(tile));
    }
    @Override public void release(int slot) { running.remove(slot); }
    @Override public void save(int slot, NBTTagCompound tag) { running.get(slot).save(tag); }
    @Override public void restore(int slot, ResourceLocation id, int parallel, NBTTagCompound tag) {
        running.put(slot, new RecipeExecution(Objects.requireNonNull(book.get(id), "Missing recipe " + id), parallel, tag));
    }
}
