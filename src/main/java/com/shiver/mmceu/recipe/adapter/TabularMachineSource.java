package com.shiver.mmceu.recipe.adapter;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.PrototypeBuilder;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidStack;

public class TabularMachineSource<R> implements RecipeSource<R> {
    private final ResourceLocation id;
    private final Supplier<? extends Collection<R>> recipes;
    private final BiConsumer<R, Row> mapper;

    public TabularMachineSource(String id, Supplier<? extends Collection<R>> recipes, BiConsumer<R, Row> mapper) {
        this.id = NamespaceAliases.parse(id);
        this.recipes = Objects.requireNonNull(recipes);
        this.mapper = Objects.requireNonNull(mapper);
    }

    @Override
    public ResourceLocation id() {
        return id;
    }

    @Override
    public Collection<R> rawRecipes() {
        return recipes.get();
    }

    @Override
    public void extract(R raw, PrototypeBuilder out) {
        Row row = new Row(out);
        mapper.accept(raw, row);
        if (!row.input || !row.output) {
            out.skip();
        }
    }

    public static ItemRequirementStack item(ItemStack stack, long amount) {
        int meta = stack.getItemDamage() == net.minecraftforge.oredict.OreDictionary.WILDCARD_VALUE
                ? stack.getItemDamage()
                : stack.getMetadata();
        return new ItemRequirementStack(stack.getItem(), meta, stack.getTagCompound(), amount);
    }

    public static List<List<ItemRequirementStack>> inputVariants(List<List<ItemRequirementStack>> slots) {
        List<List<ItemRequirementStack>> variants = Collections.singletonList(Collections.emptyList());
        for (List<ItemRequirementStack> slot : slots) {
            Map<Long, List<ItemRequirementStack>> costs = new LinkedHashMap<>();
            for (ItemRequirementStack option : slot) {
                costs.computeIfAbsent(option.amount(), ignored -> new ArrayList<>())
                        .add(option);
            }
            List<List<ItemRequirementStack>> next = new ArrayList<>();
            for (List<ItemRequirementStack> options : costs.values()) {
                ItemRequirementStack line = options.size() == 1
                        ? options.get(0)
                        : new ItemRequirementStack(options, options.get(0).amount());
                for (List<ItemRequirementStack> prefix : variants) {
                    List<ItemRequirementStack> inputs = new ArrayList<>(prefix);
                    inputs.add(line);
                    next.add(inputs);
                }
            }
            variants = next;
        }
        return variants;
    }

    public static final class Row {
        private final PrototypeBuilder out;
        private boolean input, output;

        public Row modifierMode(PrototypeBuilder.ModifierMode mode) {
            out.modifierMode(mode);
            return this;
        }

        public Row unmodified(RecipeRequirement<?, ?, ?> line) {
            if (line.io == INPUT) {
                input = true;
            } else {
                output = true;
            }
            out.unmodified(line);
            return this;
        }

        private Row(PrototypeBuilder out) {
            this.out = out;
        }

        public int index() {
            return out.rowIndex();
        }

        public Row priority(int value) {
            out.priority(value);
            return this;
        }

        public Row adaptedPrefix(String prefix) {
            out.adaptedPrefix(prefix);
            return this;
        }

        public Row id(ResourceLocation id) {
            out.recipeId(id);
            return this;
        }

        public Row preCheck(PreCheckHook hook, String... tooltips) {
            out.preCheck(hook, tooltips);
            return this;
        }

        public Row mod(String mod) {
            out.sourceMod(mod);
            return this;
        }

        public Row duration(int ticks) {
            out.duration(ticks);
            return this;
        }

        public Row energyTotal(long amount) {
            out.energyTotal(amount);
            return this;
        }

        public Row energyPerTick(long amount) {
            out.energyPerTick(amount);
            return this;
        }

        public Row durationFromEnergy(long total, int rate) {
            if (rate < 1 || total < 0) {
                throw new IllegalArgumentException("Invalid energy");
            }
            return duration((int) Math.max(1, Math.min(Integer.MAX_VALUE, Math.round((double) total / rate))))
                    .energyPerTick(rate);
        }

        public Row centrifugeEnergy(long total, int rate) {
            if (total < 0 || rate <= 0) throw new IllegalArgumentException("Invalid energy");
            return duration((int) Math.max(1, Math.min(Integer.MAX_VALUE, total / rate)))
                    .energyPerTick(rate);
        }

        public Row add(RecipeRequirement<?, ?, ?> line) {
            if (line.io == INPUT) {
                input = true;
            } else {
                output = true;
            }
            out.add(line);
            return this;
        }

        public Row input(ItemStack stack) {
            return input(stack, "");
        }

        public Row input(ItemStack stack, String tag) {
            if (stack == null || stack.isEmpty()) {
                return skip();
            }
            return add(new RecipeRequirement<>(ITEM, INPUT, item(stack, stack.getCount()), false, 1, tag, true, false));
        }

        public Row input(ItemRequirementStack ingredient) {
            return add(new RecipeRequirement<>(ITEM, INPUT, ingredient));
        }

        public Row choices(Iterable<ItemStack> choices, long amount) {
            List<ItemRequirementStack> list = new ArrayList<>();
            for (ItemStack choice : choices) {
                if (choice != null && !choice.isEmpty()) {
                    list.add(item(choice, amount));
                }
            }
            return alternatives(list, amount);
        }

        public Row alternatives(List<ItemRequirementStack> choices, long amount) {
            if (choices.isEmpty() || amount <= 0) {
                return skip();
            }
            return input(
                    choices.size() == 1
                            ? choices.get(0).withAmount(amount)
                            : new ItemRequirementStack(choices, amount));
        }

        public Row output(ItemStack stack) {
            return output(stack, 1);
        }

        /** Keep the complete probability until adapter chance modifiers have been applied. */
        public Row secondaryOutput(ItemStack stack, double chance) {
            if (stack == null || stack.isEmpty() || chance <= 0) return this;
            if (!Double.isFinite(chance)) throw new IllegalArgumentException("Invalid chance");
            out.secondary(
                    new RecipeRequirement<>(
                            ITEM,
                            OUTPUT,
                            item(stack, stack.getCount()),
                            false,
                            (float) Math.min(1, chance),
                            "",
                            true,
                            false),
                    chance);
            output = true;
            return this;
        }

        public Row output(ItemStack stack, double chance) {
            if (stack == null || stack.isEmpty() || chance <= 0) {
                return this;
            }
            if (!Double.isFinite(chance)) {
                throw new IllegalArgumentException("Invalid chance");
            }
            long guaranteed = (long) chance;
            if (guaranteed > 0) {
                add(new RecipeRequirement<>(
                        ITEM, OUTPUT, item(stack, Math.multiplyExact(guaranteed, stack.getCount()))));
            }
            float extra = (float) (chance - guaranteed);
            if (extra > 0) {
                add(new RecipeRequirement<>(
                        ITEM, OUTPUT, item(stack, stack.getCount()), false, extra, "", true, false));
            }
            return this;
        }

        public Row input(FluidStack stack) {
            return fluid(stack, INPUT, 1);
        }

        public Row output(FluidStack stack) {
            return output(stack, 1);
        }

        public Row output(FluidStack stack, float chance) {
            return fluid(stack, OUTPUT, chance);
        }

        private Row fluid(FluidStack stack, HatchRole role, float chance) {
            if (stack == null || stack.amount <= 0) {
                return role == INPUT ? skip() : this;
            }
            if (chance <= 0.0f) {
                return this;
            }
            return add(new RecipeRequirement<>(
                    FLUID,
                    role,
                    new FluidRequirementStack(stack.getFluid(), stack.tag, stack.amount),
                    false,
                    Math.min(1, chance),
                    "",
                    true,
                    false));
        }

        public Row skip() {
            out.skip();
            return this;
        }
    }
}
