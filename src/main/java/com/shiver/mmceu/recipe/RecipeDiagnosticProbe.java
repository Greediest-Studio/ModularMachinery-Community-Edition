package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.recipe.ParallelRecipeSolver.*;

import com.shiver.mmceu.api.machine.SearchVersionSnapshot;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeStack;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.resource.CycleResource;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import com.shiver.mmceu.machine.TileController;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.util.ResourceLocation;

public final class RecipeDiagnosticProbe {
    public enum Reason {
        NONE,
        NO_RECIPES,
        MODE,
        ENVIRONMENT,
        SMART,
        ITEM,
        FLUID,
        GAS,
        MAGIC,
        ENERGY,
        OUTPUT,
        PRE_CHECK,
        POST_CHECK,
        THREAD
    }

    public static final class Result {
        public static final Result EMPTY = new Result(Reason.NONE, null, "", 0, 0);
        public final Reason reason;
        public final ResourceLocation recipe;
        public final String key, detail;
        public final int satisfied, total;

        private Result(String hatchFailure) {
            reason = Reason.PRE_CHECK;
            recipe = null;
            key = hatchFailure;
            detail = "";
            satisfied = total = 0;
        }

        private Result(Reason reason, ResourceLocation recipe, String detail, int satisfied, int total) {
            this.reason = reason;
            this.recipe = recipe;
            this.detail = detail;
            this.satisfied = satisfied;
            this.total = total;
            key = reason == Reason.NONE ? "" : "mmceu.probe." + reason.name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public static Result request(TileController tile) {
        if (tile.structure() == null
                || !tile.canRun()
                || tile.isInvalid()
                || tile.getWorld() != null && tile.getWorld().isRemote) {
            return Result.EMPTY;
        }
        String failure = tile.hatchFailure();
        if (failure != null) {
            return new Result(failure);
        }
        if (tile.nextActiveSlot(0) >= 0) return Result.EMPTY;
        if (tile.driver() instanceof CompiledRecipeDriver driver) {
            return driver.inspect(tile);
        }
        return Result.EMPTY;
    }

    private CompiledRecipeBook book;
    private RecipeInventory inventory;
    private long revision, modeVersion, modifierVersion;
    private int mode;
    private SearchVersionSnapshot versions;
    private ResourceLocation rejected;
    private String message;
    private boolean post;
    private Result cached;
    private Environment environment;

    private static final class Environment implements ConditionContext {
        private ConditionContext source;
        private Integer dimension, altitude;
        private ResourceLocation biome;
        private boolean readBiome;
        private Long time;
        private Boolean rain, thunder;
        private final Map<String, String> custom = new HashMap<>();

        Environment(ConditionContext source) {
            this.source = source;
        }

        @Override
        public int dimension() {
            return dimension = source.dimension();
        }

        @Override
        public int altitude() {
            return altitude = source.altitude();
        }

        @Override
        public ResourceLocation biome() {
            readBiome = true;
            return biome = source.biome();
        }

        @Override
        public long worldTime() {
            return time = source.worldTime();
        }

        @Override
        public boolean raining() {
            return rain = source.raining();
        }

        @Override
        public boolean thundering() {
            return thunder = source.thundering();
        }

        @Override
        public String customData(String key) {
            String value = source.customData(key);
            custom.put(key, value);
            return value;
        }

        boolean unchanged(ConditionContext context) {
            if (dimension != null && dimension != context.dimension()
                    || altitude != null && altitude != context.altitude()
                    || readBiome && !Objects.equals(biome, context.biome())
                    || time != null && time != context.worldTime()
                    || rain != null && rain != context.raining()
                    || thunder != null && thunder != context.thundering()) {
                return false;
            }
            for (var entry : custom.entrySet()) {
                if (!Objects.equals(entry.getValue(), context.customData(entry.getKey()))) {
                    return false;
                }
            }
            return true;
        }
    }

    Result inspect(CompiledRecipeBook next, RecipeQuery query, ResourceLocation cancelled, boolean after, String text) {
        TileController tile = query.machine instanceof TileController t ? t : null;
        long current = query.inventory.refresh();
        if (cached != null
                && book == next
                && inventory == query.inventory
                && revision == current
                && mode == query.mode
                && modeVersion == query.modeVersion
                && modifierVersion == query.modifiers.modifierVersion
                && Objects.equals(cancelled, rejected)
                && Objects.equals(text, message)
                && after == post
                && (tile == null || versions != null && tile.matches(versions))
                && environment.unchanged(query.context)) {
            return cached;
        }
        cached = null;
        book = next;
        inventory = query.inventory;
        revision = current;
        mode = query.mode;
        modeVersion = query.modeVersion;
        modifierVersion = query.modifiers.modifierVersion;
        rejected = cancelled;
        message = text;
        post = after;
        if (tile != null) {
            tile.hatches().syncLiveRevisions();
            versions = tile.captureVersions();
        }
        environment = new Environment(query.context);
        Candidate best = null;
        for (int i = 0; i < book.size(); i++) {
            CompiledRecipe recipe = book.at(i);
            Candidate gates = gates(recipe, query);
            for (int g = 0; g < inventory.scopes.length; g++) {
                Candidate candidate = new Candidate(gates);
                evaluate(candidate, recipe, query, inventory.scopes[g]);
                if (candidate.betterThan(best)) {
                    best = candidate;
                }
            }
        }
        environment.source = null;
        cached = best == null ? new Result(Reason.NO_RECIPES, null, "", 0, 0) : best.result();
        return cached;
    }

    private Candidate gates(CompiledRecipe recipe, RecipeQuery q) {
        Candidate c = new Candidate(recipe.id);
        if (!recipe.modeSelections.isEmpty()) {
            recipe.modeSelections.forEach(
                    (group, value) -> c.check(value.equals(q.selections.get(group)), Reason.MODE, group + "=" + value));
        } else if (recipe.requiredModeMask != -1) {
            c.check((recipe.requiredModeMask & (1 << q.mode)) != 0, Reason.MODE, "");
        }
        if (!recipe.threadName.isEmpty()) {
            boolean found = recipe.threadName.equals(q.threadName);
            if (q.machine instanceof TileController tile) {
                found |= tile.structure().definition.meta.coreThreads.contains(recipe.threadName);
            }
            c.check(found, Reason.THREAD, recipe.threadName);
        }
        for (RecipeCondition condition : recipe.conditions()) {
            boolean ok = condition.test(environment);
            c.check(ok, Reason.ENVIRONMENT, condition.failureKey());
        }
        return c;
    }

    private void evaluate(Candidate c, CompiledRecipe recipe, RecipeQuery q, RecipeInventory.Scope scope) {
        boolean failed = recipe.id.equals(rejected) && message != null;
        if (failed && !post) {
            c.check(false, Reason.PRE_CHECK, message);
        }
        for (var smart : recipe.smartInterfaces) {
            c.check(
                    inventory.accepts(scope.group, smart),
                    Reason.SMART,
                    q.smartFailures.getOrDefault(smart.type, smart.type + " " + smart.minValue + "~" + smart.maxValue));
        }
        RecipeCheck check = new RecipeCheck(q, scope);
        check.base = recipe;
        CompiledRecipe adjusted = check.adjusted();
        long ticks = duration(adjusted, q.modifiers, check);
        double rate = durationMultiplier(adjusted, ticks);
        for (int i = 0; i < adjusted.inputCount(); i++) {
            bucket(
                    c,
                    adjusted.input(i),
                    scope,
                    factor(q.modifiers, check, adjusted.input(i).ordinal, true),
                    rate,
                    true,
                    q.modifiers.tickEnergy);
        }
        if (!q.ignoreOverflow) {
            boolean routed = false;
            if (mayRecycle(adjusted, scope)) {
                if (adjusted.hasAdvancedInputs) check.items = AdvancedInputs.previewInputs(adjusted, scope, check);
                routed = new RecipeExecution(new Match(adjusted, 1, scope, q, check, ticks, rate), true).fitsCycle();
            }
            for (int i = 0; i < adjusted.outputCount(); i++) {
                bucket(
                        c,
                        adjusted.output(i),
                        scope,
                        routed ? 0 : factor(q.modifiers, check, adjusted.output(i).ordinal, false),
                        rate,
                        false,
                        1);
            }
        }
        if (failed && post) {
            c.check(false, Reason.POST_CHECK, message);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static void bucket(
            Candidate c,
            CompiledRecipe.Bucket b,
            RecipeInventory.Scope scope,
            double factor,
            double rate,
            boolean input,
            double tickEnergy) {
        boolean[] items = input && b.type instanceof ItemResourceType && factor > 0
                ? AdvancedInputs.preview(b, scope, factor)
                : null;
        TransactionLog tx = new TransactionLog();
        TransactionLog ticking = null;
        try {
            for (int i = 0; i < b.size(); i++) {
                RecipeRequirement line = b.get(i);
                if (line.isTriggered()
                        || !input && (line.ignoreOutputCheck || line.chance == 0)
                        || line.stack instanceof ItemRequirementStack item && item.optional()) {
                    continue;
                }
                double effective = tickFactor(line, factor, tickEnergy);
                boolean ok = effective <= 0;
                if (!ok && items != null) {
                    ok = items[i];
                } else if (!ok) {
                    ResourceType type = b.type;
                    Object value = scaled(line, effective, rate);
                    if (input && line.perTick && type instanceof CycleResource && ticking == null)
                        ticking = new TransactionLog();
                    TransactionLog phase = input && line.perTick && ticking != null ? ticking : tx;
                    List handlers = scope.handlers(b.ordinal, input, line.selectorTag);
                    ok = input
                            ? type.reserveInput(value, 1, handlers, phase)
                            : type.reserveOutput(value, 1, handlers, tx);
                    if (!ok) {
                        phase.clear();
                    }
                }
                c.check(ok, input ? kind(line) : Reason.OUTPUT, ok ? "" : describe(line, effective, rate));
            }
        } finally {
            tx.clear();
            if (ticking != null) ticking.clear();
        }
    }

    private static Reason kind(RecipeRequirement<?, ?, ?> line) {
        if (line.stack instanceof EnergyRequirementStack) {
            return Reason.ENERGY;
        }
        if (line.stack instanceof ItemRequirementStack) {
            return Reason.ITEM;
        }
        if (line.stack instanceof FluidRequirementStack) {
            return Reason.FLUID;
        }
        return "gas".equals(line.type.id().getPath()) ? Reason.GAS : Reason.MAGIC;
    }

    private static String describe(RecipeRequirement<?, ?, ?> line, double factor, double rate) {
        if (line.stack instanceof ItemRequirementStack s) {
            if (s.item() != null) {
                return itemStack(s).getTranslationKey() + ".name";
            }
            if (s.oreName() != null) {
                return s.oreName();
            }
            List<String> names = new ArrayList<>();
            for (var child : s.alternatives()) {
                names.add(
                        child.item() == null
                                ? child.oreName()
                                : itemStack(child).getDisplayName());
            }
            return String.join(" / ", names);
        }
        if (line.stack instanceof FluidRequirementStack s) {
            return s.fluid().getUnlocalizedName();
        }
        if (line.stack instanceof EnergyRequirementStack s) {
            return amount(line, factor, rate) + (line.perTick ? " FE/t" : " FE");
        }
        if (line.stack instanceof RecipeStack<?> s && !s.diagnosticName().isEmpty()) {
            return s.diagnosticName();
        }
        return line.type.id().getPath();
    }

    private static net.minecraft.item.ItemStack itemStack(ItemRequirementStack item) {
        if (item.isExact()) {
            return item.output(1);
        }
        var stack = new net.minecraft.item.ItemStack(item.item());
        stack.setTagCompound(item.tag());
        return stack;
    }

    private static final class Candidate {
        final ResourceLocation id;
        int passed, total;
        Reason reason = Reason.NONE;
        String detail = "";

        Candidate(ResourceLocation id) {
            this.id = id;
        }

        Candidate(Candidate gates) {
            id = gates.id;
            passed = gates.passed;
            total = gates.total;
            reason = gates.reason;
            detail = gates.detail;
        }

        void check(boolean ok, Reason failure, String value) {
            total++;
            if (ok) {
                passed++;
            } else if (reason == Reason.NONE) {
                reason = failure;
                detail = value;
            }
        }

        boolean betterThan(Candidate other) {
            if (other == null) {
                return true;
            }
            if (reason == Reason.NONE || other.reason == Reason.NONE) {
                return other.reason != Reason.NONE;
            }
            long diff = (long) passed * other.total - (long) other.passed * total;
            if (diff != 0) {
                return diff > 0;
            }
            return passed > other.passed;
        }

        Result result() {
            return new Result(reason, id, detail, passed, total);
        }
    }
}
