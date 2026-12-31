package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.machine.CommitProposal;
import com.shiver.mmceu.api.machine.ExecutionPreview;
import com.shiver.mmceu.api.machine.ExecutionSlotView;
import com.shiver.mmceu.api.machine.SearchProposal;
import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.ReloadPolicy;
import com.shiver.mmceu.machine.RecipeDriver;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.TickCost;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.machine.component.ModifierLedger.ResolvedModifiers;
import com.shiver.mmceu.recipe.ParallelRecipeSolver.Match;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.function.Function;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

public class CompiledRecipeDriver implements RecipeDriver {
    private CompiledRecipeBook book;
    private long version;
    private final ResourceLocation machineId;
    private final Function<TileController, ConditionContext> environment;
    private final Map<Integer, RecipeExecution> running = new HashMap<>();
    private final Map<Integer, RecipeInventory> boundInventories = new HashMap<>();
    private final Map<Integer, CompiledRecipeBook.Cache> caches = new HashMap<>();
    private RecipeInventory inventory;
    private CompiledRecipeBook.Cache emptyInputs;
    private SearchVersionSnapshot emptyPass;
    private String emptyThread;
    private RecipeDiagnosticProbe diagnostic;
    private SearchVersionSnapshot rejectedAt;
    private ResourceLocation rejectedRecipe;
    private boolean postRejected;

    RecipeDiagnosticProbe.Result inspect(TileController tile) {
        if (book == null) {
            return RecipeDiagnosticProbe.Result.EMPTY;
        }
        if (diagnostic == null) {
            diagnostic = new RecipeDiagnosticProbe();
        }
        boolean current = rejectedAt != null && tile.matches(rejectedAt);
        return diagnostic.inspect(
                book,
                query(tile, 0),
                current ? rejectedRecipe : null,
                postRejected,
                current ? tile.metrics().recipeFailure() : null);
    }

    public CompiledRecipeDriver(CompiledRecipeBook book) {
        this(book, tile -> new ConditionContext() {
            @Override
            public int dimension() {
                return tile.getWorld() == null ? 0 : tile.getWorld().provider.getDimension();
            }

            @Override
            public ResourceLocation biome() {
                return tile.getWorld() == null
                        ? null
                        : tile.getWorld().getBiome(tile.getPos()).getRegistryName();
            }

            @Override
            public long worldTime() {
                return tile.getWorld() == null
                        ? tile.currentTick()
                        : tile.getWorld().getWorldTime();
            }

            @Override
            public int altitude() {
                return tile.getPos().getY();
            }

            @Override
            public boolean raining() {
                return tile.getWorld() != null && tile.getWorld().isRaining();
            }

            @Override
            public boolean thundering() {
                return tile.getWorld() != null && tile.getWorld().isThundering();
            }
        });
    }

    public CompiledRecipeDriver(CompiledRecipeBook book, Function<TileController, ConditionContext> environment) {
        this.book = Objects.requireNonNull(book);
        machineId = book.machineId;
        this.environment = Objects.requireNonNull(environment);
    }

    @Override
    public long registryVersion() {
        return version;
    }

    public CompiledRecipeBook book() {
        return book;
    }

    @Override
    public boolean usesBook(CompiledRecipeBook candidate) {
        return book == candidate;
    }

    @Override
    public ModifierLedger.Factor modifier(FunctionalSlot slot, Object tile) {
        NBTTagCompound data = slot.metadata();
        if (data == null || !data.hasKey("Duration")) {
            return null;
        }
        return ModifierLedger.Factor.read(data);
    }

    @Override
    public boolean onRegistryReloaded(RegistrySnapshot next, ReloadPolicy policy) {
        CompiledRecipeBook replacement = next.books.get(machineId);
        boolean keep = policy == ReloadPolicy.MIGRATE_IF_COMPATIBLE && replacement != null;
        Map<Integer, RecipeExecution> migrated = new HashMap<>();
        if (keep) {
            for (Map.Entry<Integer, RecipeExecution> entry : running.entrySet()) {
                RecipeExecution old = entry.getValue();
                CompiledRecipe recipe = replacement.get(old.recipe.id);
                if (!old.compatible(recipe)) {
                    keep = false;
                    break;
                }
                NBTTagCompound data = new NBTTagCompound();
                old.save(data);
                data.setLong("Duration", old.duration);
                migrated.put(
                        entry.getKey(), new RecipeExecution(recipe, old.parallel, data, replacement.registry, owner));
            }
        }
        running.clear();
        boundInventories.clear();
        if (keep) {
            running.putAll(migrated);
        }
        invalidateInventory();
        book = replacement;
        version = next.snapshotVersion;
        return keep;
    }

    private long routingVersion;

    private RecipeInventory inventory(TileController tile) {
        if (inventory == null || routingVersion != tile.hatches().routingVersion()) {
            if (inventory != null) {
                caches.clear();
            }
            emptyInputs = null;
            emptyPass = null;
            inventory = RecipeInventory.from(book.registry, tile.hatches());
            routingVersion = tile.hatches().routingVersion();
        }
        return inventory;
    }

    @Override
    public void structureChanged(boolean formed) {
        if (!formed || running.isEmpty()) return;
        for (var entry : running.entrySet()) {
            RecipeExecution work = entry.getValue();
            if (work.providerPos == null) continue;
            RecipeInventory current = inventory(owner);
            if (current.resumeLock(work)) boundInventories.put(entry.getKey(), current);
        }
    }

    @Override
    public void invalidateInventory() {
        inventory = null;
        emptyInputs = null;
        emptyPass = null;
        diagnostic = null;
        rejectedAt = null;
        caches.clear();
    }

    private TileController owner;

    @Override
    public void bound(TileController tile) {
        owner = tile;
    }

    protected long[] extraCandidates(int slot) {
        return null;
    }

    protected com.shiver.mmceu.api.recipe.PreCheckHook preCheck(int slot, CompiledRecipe recipe) {
        return null;
    }

    protected boolean hasPostChecks() {
        return false;
    }

    protected boolean postCheck(int slot, Match match) {
        return true;
    }

    protected com.shiver.mmceu.api.recipe.ResultChance chance(int slot, RecipeExecution batch, boolean input) {
        return null;
    }

    protected RecipeExecution execution(int slot) {
        return running.get(slot);
    }

    @Override
    public boolean recipeEvents(ResourceLocation id) {
        CompiledRecipe recipe = book == null ? null : book.get(id);
        if (recipe != null && (recipe.recipeTick || recipe.hasTriggerRequirement || recipe.commands.hasProcessing())) {
            return true;
        }
        for (RecipeExecution exec : running.values()) {
            if (id.equals(exec.recipe.id)
                    && (exec.recipe.hasTriggerRequirement || exec.recipe.commands.hasProcessing())) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean factoryEvents(ResourceLocation id) {
        return book != null && book.get(id) != null && book.get(id).factoryTick;
    }

    protected static int availableParallelism(TileController tile, int slot) {
        MachineBehaviorSpec spec = tile.structure().definition.behavior;
        return ExecutionSlotPool.availableParallelism(
                tile.slots(),
                tile.hatches().effectiveParallelLimit(spec),
                slot,
                spec.evenParallelismDistribution || tile.hatches().hasParallelEqualizer());
    }

    private RecipeQuery query(TileController tile, int slot) {
        MachineBehaviorSpec spec = tile.structure().definition.behavior;
        int parallelCap = availableParallelism(tile, slot);
        RecipeQuery query = new RecipeQuery(
                inventory(tile),
                tile.mode(),
                tile.modeVersion(),
                tile.modifiers().resolved(),
                parallelCap,
                spec.ignoreOutputOverflow,
                environment.apply(tile));
        query.machine = tile;
        query.machineLimit = spec.defaultParallelLimit;
        query.selections = tile.modes().snapshot();
        query.smartFailures = spec.smartFailures;
        if (slot >= 0 && slot < tile.slots().size()) {
            query.threadName = tile.slots().get(slot).threadName();
        }
        return query;
    }

    private static final class Input extends SearchProposal {
        final ResourceLedgerView<?, ?>[][] groups;
        final ResolvedModifiers modifiers;
        final int mode, cap, slot, ceiling;
        final long revision;
        final Object inventoryKey;
        final Map<String, Integer> selections;
        final String threadName;
        final CompiledRecipe cached;
        final long[] extra;

        Input(
                SearchVersionSnapshot versions,
                RecipeQuery q,
                int slot,
                CompiledRecipe cached,
                long[] extra,
                int inputTypes) {
            super(versions);
            this.slot = slot;
            mode = q.mode;
            selections = q.selections;
            cap = q.cap;
            threadName = q.threadName == null ? "" : q.threadName;
            modifiers = q.modifiers;
            this.cached = cached;
            this.extra = extra;
            ceiling = q.machineLimit;
            revision = q.inventory.revision();
            inventoryKey = q.inventory.identity;
            groups = cached == null ? q.inventory.snapshot(inputTypes) : null;
        }

        @Override
        public CommitProposal readyResult() {
            return cached == null ? null : new Pending(this, null, null);
        }
    }

    private static final class Pending extends CommitProposal {
        final long[][] candidates;

        final InputLimits limits;

        Pending(Input input, long[][] candidates, InputLimits limits) {
            super(input.versions, input.slot, 1, false, false, false);
            this.candidates = candidates;
            this.limits = limits;
        }
    }

    private static final class Launch extends Start {
        final RecipeExecution execution;

        private final boolean monitorHatches;

        Launch(Pending pending, Match match, RecipeDriver driver, boolean monitorHatches) {
            super(
                    pending.versions,
                    pending.slotIndex,
                    match.duration,
                    match.recipe.id,
                    match.parallel,
                    match.recipe.hasPerTickRequirement,
                    driver.recipeEvents(match.recipe.id)
                            || match.recipe.hasTriggerRequirement
                            || match.recipe.commands.hasProcessing(),
                    driver.factoryEvents(match.recipe.id));
            execution = match.execution();
            this.monitorHatches = monitorHatches;
        }

        @Override
        public boolean timedWait() {
            return !monitorHatches && super.timedWait();
        }
    }

    @Override
    public SearchProposal prepare(TileController tile, int slot, SearchVersionSnapshot versions, long tick) {
        if (book == null || !tile.machineId().equals(book.machineId)) {
            return null;
        }
        // A single prepareSearch call shares one snapshot across its idle slots. Without
        // equalization they all have the same cap. Only skip slots without local overrides.
        if (emptyPass != null
                && emptyPass == versions
                && emptyThread.equals(tile.slots().get(slot).threadName())
                && extraCandidates(slot) == null) {
            return null;
        }
        RecipeQuery q = query(tile, slot);
        if (!book.hasRecipeForThread(q.threadName)) {
            return null;
        }
        q.inventory.refresh();
        long[] extra = extraCandidates(slot);
        if (extra == null && emptyInputs != null && emptyInputs.valid(book, q)) {
            if (tile.slots().size() > 1
                    && !tile.structure().definition.behavior.evenParallelismDistribution
                    && !tile.hatches().hasParallelEqualizer()) {
                emptyPass = versions;
                emptyThread = q.threadName;
            }
            return null;
        }
        CompiledRecipeBook.Cache cache = caches.computeIfAbsent(slot, i -> new CompiledRecipeBook.Cache());
        if (extra != null || hasPostChecks()) {
            return new Input(versions, q, slot, null, extra, book.inputTypes());
        }
        CompiledRecipe cached = book.cached(q, cache);
        if (cached == null && !book.dynamic(q.mode) && cache.valid(book, q)) {
            return null;
        }
        return new Input(versions, q, slot, cached, null, book.inputTypes());
    }

    @Override
    public Callable<CommitProposal> search(SearchProposal proposal) {
        Input input = (Input) proposal;
        CompiledRecipeBook index = book;
        return () -> {
            if (input.cached != null) return new Pending(input, null, null);
            InputLimits limits = new InputLimits(
                    input.groups.length,
                    index.size(),
                    input.cap,
                    input.ceiling,
                    input.revision,
                    input.modifiers,
                    input.inventoryKey);
            long[][] candidates = index.shortlist(
                    input.groups,
                    input.mode,
                    input.modifiers,
                    input.cap,
                    input.threadName,
                    input.selections,
                    input.extra,
                    limits);
            return new Pending(input, candidates, limits);
        };
    }

    @Override
    public CommitProposal resolve(TileController tile, CommitProposal result) {
        Pending pending = (Pending) result;
        RecipeQuery q = query(tile, result.slotIndex);
        CompiledRecipeBook.Cache cache = caches.get(result.slotIndex);
        long[] extra = extraCandidates(result.slotIndex);
        boolean before = extra != null;
        if (before || hasPostChecks()) {
            q.postCheck = match -> postCheck(result.slotIndex, match);
        }
        if (before) {
            q.hooks = (recipe, context) -> {
                com.shiver.mmceu.api.recipe.PreCheckHook hook = preCheck(result.slotIndex, recipe);
                if (hook != null) {
                    hook.check(context);
                }
            };
        }
        // Scope offsets may have shifted while a detached shortlist was in flight.
        if (pending.limits != null) {
            q.inventory.refreshIsolatedIfNeeded();
            if (!pending.limits.valid(q)) {
                // Neither the candidate offsets nor a negative result can be reused.
                // The scheduler has released this job and can dispatch a fresh snapshot.
                tile.requestSearch();
                return null;
            }
            q.limits = pending.limits;
        }
        Match match = pending.candidates == null ? book.find(q, cache) : book.choose(q, pending.candidates);
        // Share only a proven empty input shortlist across equivalent factory slots. A rejected
        // script, unavailable thread, environment or full output must always be reconsidered.
        boolean noInputs = match == null && !before && q.limits != null && empty(pending.candidates);
        if (noInputs && (tile.slots().size() > 1 || q.postCheck != null || book.dynamic(q.mode))) {
            if (emptyInputs == null) emptyInputs = new CompiledRecipeBook.Cache();
            emptyInputs.record(book, q, null);
        }
        if (q.postCheck == null && !book.dynamic(q.mode)) {
            cache.record(book, q, match);
        }
        tile.metrics().recipeFailure(match == null ? q.failure() : null);
        rejectedAt = match == null && q.rejected != null ? result.versions : null;
        if (rejectedAt != null) {
            rejectedRecipe = q.rejected.id;
            postRejected = q.postRejected;
        }
        if (match == null) {
            java.util.List<com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot> slots = tile.slots();
            for (int i = result.slotIndex + 1; i < slots.size(); i++) {
                com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot other = slots.get(i);
                if (other.active()) {
                    continue;
                }
                String candidateThread = other.threadName();
                if (noInputs && candidateThread.equals(q.threadName) && extraCandidates(i) != null) {
                    tile.continueThreadSearch(i);
                    break;
                }
                if (candidateThread.equals(q.threadName) || !book.hasRecipeForThread(candidateThread)) {
                    continue;
                }
                boolean alreadyTried = false;
                for (int prev = 0; prev < result.slotIndex; prev++) {
                    com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot earlier = slots.get(prev);
                    if (!earlier.active() && earlier.threadName().equals(candidateThread)) {
                        alreadyTried = true;
                        break;
                    }
                }
                if (!alreadyTried) {
                    tile.continueThreadSearch(i);
                    break;
                }
            }
            return null;
        }
        return new Launch(pending, match, this, tile.monitorsHatches());
    }

    private static boolean empty(long[][] candidates) {
        for (long[] group : candidates) {
            for (long word : group) if (word != 0) return false;
        }
        return true;
    }

    @Override
    public long energyPerTick(int slot, boolean input) {
        RecipeExecution batch = running.get(slot);
        return batch == null ? 0 : batch.energyPerTick(input);
    }

    @Override
    public java.util.List<ExecutionPreview> outputPreview(int slot) {
        RecipeExecution batch = running.get(slot);
        return batch == null ? java.util.Collections.emptyList() : batch.outputPreview();
    }

    @Override
    public java.util.List<net.minecraft.item.ItemStack> dynamicOutputs(int slot) {
        RecipeExecution batch = running.get(slot);
        return batch == null ? java.util.Collections.emptyList() : batch.dynamicOutputs();
    }

    @Override
    public void started(ExecutionSlotView slot) {
        RecipeExecution execution = running.get(slot.slotIndex());
        if (execution != null && owner != null && !execution.recipe.commands.startCommands.isEmpty()) {
            com.shiver.mmceu.machine.ControllerCommandSender.execute(owner, execution.recipe.commands.startCommands);
        }
        if (execution != null) {
            onStarted(slot, execution);
        }
    }

    protected void onStarted(ExecutionSlotView slot, RecipeExecution execution) {
        execution.prepareDynamicOutputs();
    }

    @Override
    public void recipeTick(TileController tile, ExecutionSlotView slot, long tick) {
        RecipeExecution execution = running.get(slot.slotIndex());
        if (execution == null) {
            return;
        }
        long nextElapsed = slot.elapsedTicks() + 1;
        if (execution.recipe.hasTriggerRequirement) {
            com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason reason =
                    execution.executeTriggers(inventory(tile), nextElapsed);
            if (reason != com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason.NONE) {
                if (slot instanceof com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot s) {
                    s.stall(reason);
                }
                return;
            }
        }
        if (execution.recipe.commands.hasProcessing()) {
            com.shiver.mmceu.machine.ControllerCommandSender.execute(
                    tile, execution.recipe.commands.processingCommandsAt(nextElapsed));
        }
    }

    @Override
    public long recalculate(ExecutionSlotView slot, ModifierLedger.ResolvedModifiers modifiers) {
        RecipeExecution execution = running.get(slot.slotIndex());
        return execution == null ? slot.durationTicks() : execution.recalculate(modifiers, book.registry);
    }

    @Override
    public void progressChanged(ExecutionSlotView slot) {
        RecipeExecution batch = running.get(slot.slotIndex());
        if (batch != null) {
            batch.progressChanged(slot.elapsedTicks(), slot.durationTicks());
        }
    }

    @Override
    public TickCost bindStart(TileController tile, Start proposal) {
        return ((Launch) proposal).execution.bind(inventory(tile));
    }

    @Override
    public boolean commit(TileController tile, Start proposal) {
        RecipeInventory inv = inventory(tile);
        RecipeExecution execution = ((Launch) proposal).execution;
        if (!execution.start(chance(proposal.slotIndex, execution, true))) {
            return false;
        }
        running.put(proposal.slotIndex, execution);
        boundInventories.put(proposal.slotIndex, inv);
        inv.notifyRecipeStarted(execution.group);
        return true;
    }

    @Override
    public TickCost bind(TileController tile, ResourceLocation recipe, int slot, int parallelism) {
        return running.get(slot).bind(inventory(tile));
    }

    @Override
    public boolean finish(TileController tile, ExecutionSlotView slot) {
        RecipeExecution execution = running.get(slot.slotIndex());
        if (!execution.finish(
                inventory(tile), execution.outputsRolled() ? null : chance(slot.slotIndex(), execution, false))) {
            return false;
        }
        inventory(tile).completedCraft();
        // 仅在输出提交成功时记为一次完成（涵盖工厂多槽位与阻塞重试）
        if (tile.monitorsHatches()) {
            tile.hatches().completed(tile.structure().definition.behavior, execution.recipe.maintenanceMultiplier);
            tile.checkHatches();
        }
        if (!execution.recipe.commands.finishCommands.isEmpty()) {
            com.shiver.mmceu.machine.ControllerCommandSender.execute(tile, execution.recipe.commands.finishCommands);
        }
        return true;
    }

    @Override
    public void release(int slot) {
        RecipeExecution removed = running.remove(slot);
        RecipeInventory inv = boundInventories.remove(slot);
        if (removed != null) {
            RecipeInventory target = inv != null ? inv : inventory;
            if (target != null) {
                target.notifyRecipeFinished(removed, running.isEmpty());
            }
        }
    }

    @Override
    public void save(int slot, NBTTagCompound tag) {
        running.get(slot).save(tag);
    }

    @Override
    public boolean hasRecipe(ResourceLocation id) {
        return book != null && book.get(id) != null;
    }

    @Override
    public void restore(int slot, ResourceLocation id, int parallel, NBTTagCompound tag) {
        running.put(
                slot,
                new RecipeExecution(
                        Objects.requireNonNull(book.get(id), "Missing recipe " + id),
                        parallel,
                        tag,
                        book.registry,
                        owner));
    }
}
