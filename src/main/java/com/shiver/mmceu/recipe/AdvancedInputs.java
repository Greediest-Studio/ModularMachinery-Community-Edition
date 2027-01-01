package com.shiver.mmceu.recipe;

import com.shiver.mmceu.api.machine.MachineHandle;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.CompiledRecipe.Bucket;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.ResultChance;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.hatch.resource.ItemLedger;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemResourceType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.item.ItemStack;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

final class AdvancedInputs {
    private final MachineHandle machine;
    final int bucketIndex;
    private final Slot[] slots;
    private final Row[] rows;
    private final List<Row> catalysts = new ArrayList<>();
    private final ItemResourceType type;
    private final int ordinal;
    private final double initialFactor;
    private final boolean preview, tickOnly;

    private static final class Slot {
        final IItemHandler handler;
        final int index, available;
        final ItemStack original;
        int count, damage;

        Slot(IItemHandler handler, int index, int available) {
            this.handler = handler;
            this.index = index;
            this.available = available;
            original = handler.getStackInSlot(index).copy();
        }

        void reset() {
            count = available;
            damage = original.getItemDamage();
        }

        long capacity(int wear, boolean reusable) {
            int count = reusable ? available : this.count;
            if (count == 0) {
                return 0;
            }
            if (wear == 0) {
                return count;
            }
            int damage = reusable ? original.getItemDamage() : this.damage;
            long max = original.getMaxDamage();
            return Math.max(1, (max - damage + wear - 1) / wear) + (count - 1L) * ((max + wear - 1) / wear);
        }

        int spend(long amount, int wear) {
            int before = count;
            if (wear == 0) {
                count -= (int) amount;
            } else {
                while (amount > 0) {
                    long uses = Math.max(1, ((long) original.getMaxDamage() - damage + wear - 1) / wear);
                    if (amount < uses) {
                        damage += (int) (amount * wear);
                        break;
                    }
                    amount -= uses;
                    count--;
                    damage = 0;
                }
            }
            return before - count;
        }
    }

    private final class Choice {
        final ItemRequirementStack base;
        ItemRequirementStack template;
        final List<Object> selected;
        long resolvedAmount = -1;
        final List<Slot> matches = new ArrayList<>();
        final int wear;
        final float chance;
        // A self-cycle capacity check and its commit must consume the same rolled alternative.
        RecipeExecution.Line rollOwner;
        boolean rolledDebit;

        Choice(ItemRequirementStack root, ItemRequirementStack base, List<Object> selected) {
            this.base = base;
            wear = root.spec == null ? 0 : root.spec.consumeDurability;
            chance = root == base || base.spec == null ? 1 : base.spec.chance;
            this.selected = selected;
        }

        void prepare(ItemRequirementStack root, long amount) {
            if (resolvedAmount == amount) {
                return;
            }
            resolvedAmount = amount;
            matches.clear();
            template = resolve(root, amount);
            if (template == null) {
                return;
            }
            for (Slot slot : slots) {
                if (!selected.contains(slot.handler)) {
                    continue;
                }
                if (wear == 0
                        ? !template.matches(slot.original)
                        : !(slot.handler instanceof IItemHandlerModifiable) || !template.matchesTool(slot.original)) {
                    continue;
                }
                if (!preview
                        && (!accepts(base.spec, slot.original) || root != base && !accepts(root.spec, slot.original))) {
                    continue;
                }
                matches.add(slot);
            }
        }

        private boolean accepts(ItemSpec spec, ItemStack stack) {
            return spec == null || spec.itemChecker == null || spec.itemChecker.matches(machine, stack.copy());
        }

        private ItemRequirementStack resolve(ItemRequirementStack root, long amount) {
            if (preview) {
                return base.withAmount(amount);
            }
            ItemRequirementStack result = ItemProducts.transform(base.withAmount(amount), base.spec, machine);
            return result == null || root == base ? result : ItemProducts.transform(result, root.spec, machine);
        }
    }

    final class Row {
        final int index;
        final ItemRequirementStack root;
        final List<Choice> choices = new ArrayList<>();
        int options;
        final boolean transformed;
        boolean enabled;

        Row(int index, RecipeRequirement<?, ?, ?> line, RecipeInventory.Scope scope) {
            this.index = index;
            root = (ItemRequirementStack) line.stack;
            List<Object> selected = scope.handlers(ordinal, true, line.selectorTag);
            if (root.spec != null && root.spec.ingredientArray) {
                for (ItemRequirementStack child : root.alternatives()) {
                    choices.add(new Choice(root, child, selected));
                }
            } else {
                choices.add(new Choice(root, root, selected));
            }
            transformed = !preview && root.transformsInput();
            prepare(line, initialFactor);
            enabled = !root.optional();
            if (!enabled && options > 0) {
                catalysts.add(this);
            }
        }

        void prepare(RecipeRequirement<?, ?, ?> line, double factor) {
            options = 0;
            for (Choice choice : choices) {
                long max = choice.base.maxAmount();
                choice.prepare(root, transformed ? scale(max, line, factor) : max);
                options += choice.matches.size();
            }
        }

        private long scale(long amount, RecipeRequirement<?, ?, ?> line, double factor) {
            return root.optional() ? amount : ItemProducts.amount(amount, line.amountAdd, factor);
        }

        boolean spend(
                RecipeRequirement<?, ?, ?> line,
                double factor,
                int p,
                TransactionLog tx,
                ResultChance source,
                RecipeExecution.Line execution) {
            boolean debit = execution != null && execution.stack != null;
            boolean roll = execution != null && (execution.attempted || tickOnly);
            double remaining = line.fixedAmount || line.chance == 0 ? 1 : p;
            for (Choice choice : choices) {
                if (choice.template == null) {
                    continue;
                }
                ItemRequirementStack cost = choice.template;
                boolean replay = roll && choice.rollOwner == execution;
                if (roll && !replay && choice.base.minAmount() != choice.base.maxAmount()) {
                    long rolled = ItemProducts.roll(choice.base.minAmount(), choice.base.maxAmount());
                    if (rolled != choice.base.maxAmount()) {
                        choice.prepare(root, transformed ? scale(rolled, line, factor) : rolled);
                        cost = choice.template;
                    }
                    if (cost == null) {
                        return false;
                    }
                }
                long unit = transformed ? cost.amount() : scale(cost.amount(), line, factor);
                if (unit == 0) {
                    return true;
                }
                boolean reusable = line.chance == 0 || choice.chance == 0;
                boolean consume = replay
                        ? choice.rolledDebit
                        : debit
                                && !reusable
                                && (!roll
                                        || choice.chance >= 1
                                        || (source == null
                                                ? ThreadLocalRandom.current().nextFloat() < choice.chance
                                                : source.canWork(choice.chance)));
                if (roll && !replay) {
                    choice.rollOwner = execution;
                    choice.rolledDebit = consume;
                }
                long target = (long) Math.ceil(remaining * unit - 1e-9);
                long left = target;
                for (Slot slot : choice.matches) {
                    long take = Math.min(left, slot.capacity(choice.wear, reusable));
                    if (take == 0) {
                        continue;
                    }
                    int count = reusable ? 0 : slot.spend(take, choice.wear);
                    if (tx != null) {
                        ItemStack actual = slot.handler.getStackInSlot(slot.index);
                        if (!ItemStack.areItemStacksEqual(actual, slot.original)) {
                            return false;
                        }
                        if (choice.wear == 0 ? !cost.matches(actual) : !cost.matchesTool(actual)) {
                            return false;
                        }
                        if (consume) {
                            if (choice.wear > 0) {
                                if (type.damage(slot.handler, slot.index, choice.wear, take, tx) != take) {
                                    return false;
                                }
                            } else if (!type.reserveSlot(slot.handler, slot.index, cost, count, tx)) {
                                return false;
                            }
                        }
                    }
                    left -= take;
                    if (left == 0) {
                        return true;
                    }
                }
                remaining -= (double) (target - left) / unit;
            }
            return false;
        }
    }

    static AdvancedInputs create(CompiledRecipe recipe, RecipeCheck check) {
        for (int i = 0; i < recipe.inputCount(); i++) {
            CompiledRecipe.Bucket b = recipe.input(i);
            if (b.type instanceof ItemResourceType) {
                return new AdvancedInputs(
                        b,
                        i,
                        check.scope,
                        check.machine(),
                        ParallelRecipeSolver.factor(check.query.modifiers, check, b.ordinal, true),
                        false);
            }
        }
        throw new IllegalStateException("Missing advanced item bucket");
    }

    static boolean trigger(
            CompiledRecipe recipe,
            RecipeInventory.Scope scope,
            MachineHandle machine,
            RecipeExecution.Line line,
            int parallel,
            TransactionLog tx) {
        scope.refresh();
        for (int i = 0; i < recipe.inputCount(); i++) {
            Bucket bucket = recipe.input(i);
            if (bucket.ordinal != line.ordinal) {
                continue;
            }
            AdvancedInputs inputs = new AdvancedInputs(bucket, i, scope, machine, line.multiplier, true);
            for (int j = 0; j < bucket.size(); j++) {
                if (bucket.get(j) != line.requirement) {
                    continue;
                }
                Row row = inputs.new Row(j, line.requirement, scope);
                for (Slot slot : inputs.slots) {
                    slot.reset();
                }
                return row.spend(line.requirement, line.multiplier, parallel, tx, null, line);
            }
        }
        return false;
    }

    private AdvancedInputs(
            Bucket b, int index, RecipeInventory.Scope scope, MachineHandle machine, double factor, boolean trigger) {
        this(b, index, scope, machine, factor, trigger, false);
    }

    private AdvancedInputs(
            Bucket b,
            int index,
            RecipeInventory.Scope scope,
            MachineHandle machine,
            double factor,
            boolean trigger,
            boolean preview) {
        this(b, index, scope, machine, factor, trigger, preview, false);
    }

    static AdvancedInputs forTick(
            Bucket b, int index, RecipeInventory.Scope scope, MachineHandle machine, double factor) {
        for (int i = 0; i < b.size(); i++) {
            if (b.get(i).perTick && b.get(i).advanced() && !b.get(i).isTriggered()) {
                scope.refresh();
                return new AdvancedInputs(b, index, scope, machine, factor, false, false, true);
            }
        }
        return null;
    }

    private AdvancedInputs(
            Bucket b,
            int index,
            RecipeInventory.Scope scope,
            MachineHandle machine,
            double factor,
            boolean trigger,
            boolean preview,
            boolean tickOnly) {
        this.preview = preview;
        this.tickOnly = tickOnly;
        this.machine = machine;
        initialFactor = factor;
        bucketIndex = index;
        type = (ItemResourceType) b.type;
        ordinal = b.ordinal;
        ItemLedger ledger = (ItemLedger) scope.balances[ordinal];
        List<Object> handlers = scope.ledgerHandlers(ordinal);
        int[] order = scope.itemOrder(ordinal, ledger);
        slots = new Slot[ledger.entryCount()];
        for (int i = 0; i < slots.length; i++) {
            int entry = order == null ? i : order[i];
            slots[i] = new Slot((IItemHandler) handlers.get(ledger.sourceAt(entry)), ledger.slotAt(entry), (int)
                    ledger.amountAt(entry));
        }
        List<Row> batch = new ArrayList<>();
        for (int i = 0; i < b.size(); i++) {
            RecipeRequirement<?, ?, ?> line = b.get(i);
            if (!trigger && !line.isTriggered() && (!tickOnly || line.perTick)) {
                batch.add(new Row(i, line, scope));
            }
        }
        rows = batch.toArray(new Row[0]);
        Arrays.sort(
                rows,
                Comparator.comparingInt((Row row) -> row.root.optional() ? 1 : 0)
                        .thenComparingInt(row -> row.options));
    }

    static AdvancedInputs previewInputs(CompiledRecipe recipe, RecipeInventory.Scope scope, RecipeCheck check) {
        for (int i = 0; i < recipe.inputCount(); i++) {
            Bucket b = recipe.input(i);
            if (b.type instanceof ItemResourceType)
                return new AdvancedInputs(
                        b,
                        i,
                        scope,
                        null,
                        ParallelRecipeSolver.factor(check.query.modifiers, check, b.ordinal, true),
                        false,
                        true);
        }
        return null;
    }

    static boolean[] preview(Bucket bucket, RecipeInventory.Scope scope, double factor) {
        AdvancedInputs inputs = new AdvancedInputs(bucket, 0, scope, null, factor, false, true);
        boolean[] satisfied = new boolean[bucket.size()];
        for (Slot slot : inputs.slots) {
            slot.reset();
        }
        for (int phase = 0; phase < 2; phase++) {
            if (phase == 1) for (Slot slot : inputs.slots) slot.reset();
            for (Row row : inputs.rows) {
                if (row.enabled && bucket.get(row.index).perTick == (phase == 1)) {
                    satisfied[row.index] = row.spend(bucket.get(row.index), factor, 1, null, null, null);
                }
            }
        }
        return satisfied;
    }

    List<Row> catalysts() {
        return catalysts;
    }

    int limit(CompiledRecipe.Bucket b, double factor, int cap) {
        for (Row row : rows) {
            if (row.transformed) {
                row.prepare(b.get(row.index), factor);
            }
        }
        if (fits(b, factor, cap, null, null, 0, null, false)) {
            return cap;
        }
        int low = 0, high = cap - 1;
        while (low < high) {
            int p = low + ((high - low + 1) >>> 1);
            if (fits(b, factor, p, null, null, 0, null, false)) {
                low = p;
            } else {
                high = p - 1;
            }
        }
        return low;
    }

    private RecipeExecution.Line[] prepared;

    boolean fits(
            CompiledRecipe.Bucket b,
            double factor,
            int p,
            TransactionLog tx,
            RecipeExecution.Line[] lines,
            int offset,
            ResultChance source,
            boolean includeCatalysts) {
        return fits(b, factor, p, tx, lines, offset, source, includeCatalysts, false);
    }

    boolean fits(
            CompiledRecipe.Bucket b,
            double factor,
            int p,
            TransactionLog tx,
            RecipeExecution.Line[] lines,
            int offset,
            ResultChance source,
            boolean includeCatalysts,
            boolean tick) {
        if (tx != null && lines != prepared) {
            prepared = lines;
            for (Row row : rows) {
                if (row.transformed) {
                    row.prepare(b.get(row.index), factor);
                }
            }
        }
        int firstPhase = tick ? 1 : 0;
        int phases = tx == null ? 2 : 1;
        for (int phase = firstPhase; phase < firstPhase + phases; phase++) {
            for (Slot slot : slots) slot.reset();
            for (Row row : rows) {
                if (!row.enabled || !includeCatalysts && row.root.optional()) continue;
                RecipeRequirement<?, ?, ?> line = b.get(row.index);
                if (line.perTick != (phase == 1)) continue;
                if (!row.spend(line, factor, p, tx, source, lines == null ? null : lines[offset + row.index]))
                    return false;
            }
        }
        return true;
    }
}
