package com.shiver.mmceu.recipe.adapter;

import static com.shiver.mmceu.api.hatch.HatchRole.INPUT;
import static com.shiver.mmceu.hatch.resource.BuiltinResources.ENERGY;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.PreCheckHook;
import com.shiver.mmceu.api.recipe.PrototypeBuilder;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.oredict.OreDictionary;

public final class SharedRecipePrototype {
    public final ResourceLocation recipeId;
    public final ResourceLocation adaptedId;
    public final String sourceModId;
    public final int baseDuration, inputItemTypeCount, outputItemTypeCount;
    final int priority;
    public final long baseEnergyTotal;
    public final Set<Key> inputItemMetaKeys, inputOreKeys, inputFluidKeys, outputKeys;
    final int features;
    final String idText;
    final CompiledRecipe sourceRecipe;
    final PreCheckHook preCheck;
    final List<String> tooltips;
    final Consumer<NBTTagCompound> initializer;
    final Map<Integer, Double> secondary;
    final PrototypeBuilder.ModifierMode modifierMode;
    private final BitSet unmodified;
    private final RecipeRequirement<?, ?, ?>[] lines;

    boolean acceptsModifiers(int index) {
        return modifierMode != PrototypeBuilder.ModifierMode.DURATION_ONLY
                && (unmodified == null || !unmodified.get(index));
    }

    private SharedRecipePrototype(Builder b) {
        secondary =
                b.secondary == null ? Collections.emptyMap() : Collections.unmodifiableMap(new HashMap<>(b.secondary));
        modifierMode = b.modifierMode;
        unmodified = b.unmodified == null ? null : (BitSet) b.unmodified.clone();
        sourceRecipe = b.sourceRecipe;
        preCheck = b.preCheck;
        tooltips = b.tooltips;
        initializer = b.initializer;
        recipeId = b.id;
        idText = recipeId.toString();
        String prefix = switch (b.source.toString()) {
            case "ic2:te_compressor", "ic2:te_macerator" -> b.source.getPath() + "_recipe_";
            case "thaumcraft:infusion_matrix" -> "auto_infusion";
            default -> b.source.getPath() + "_";
        };
        adaptedId = new ResourceLocation(b.source.getNamespace(), prefix + b.row);
        // 兼容 WhimCraft：坩埚与注魔矩阵按源注册顺序分配相反的优先级
        priority = switch (b.source.toString()) {
            case "thaumcraft:crucible" -> Integer.MAX_VALUE - b.row;
            case "thaumcraft:infusion_matrix_research" -> b.row;
            default -> 0;
        };
        sourceModId = b.mod;
        baseDuration = b.duration;
        if (b.energy > 0) {
            b.lines.add(new RecipeRequirement<>(
                    ENERGY, INPUT, new EnergyRequirementStack(b.energy, b.rate), b.rate, 1, "", true, false));
        }
        long energyTotal = b.rate ? Math.multiplyExact(b.energy, b.duration) : b.energy;
        if (b.energy == 0) {
            long sumTotal = 0;
            for (RecipeRequirement<?, ?, ?> r : b.lines) {
                if (r.io == INPUT && r.stack instanceof EnergyRequirementStack e) {
                    long part = r.perTick ? Math.multiplyExact(e.amount(), b.duration) : e.amount();
                    sumTotal = sumTotal > Long.MAX_VALUE - part ? Long.MAX_VALUE : sumTotal + part;
                }
            }
            if (sumTotal > 0) {
                energyTotal = sumTotal;
            }
        }
        baseEnergyTotal = energyTotal;
        Set<Key> items = new HashSet<>(), ores = new HashSet<>(), fluids = new HashSet<>(), outputs = new HashSet<>();
        int inputs = 0, products = 0, mask = 0;
        for (RecipeRequirement<?, ?, ?> r : b.lines) {
            if (r.stack instanceof ItemRequirementStack) {
                if (r.io == INPUT) {
                    ItemRequirementStack input = (ItemRequirementStack) r.stack;
                    if (!input.optional()) inputs++;
                } else {
                    products++;
                }
            }
            mask |= collect(r.stack, r.io, items, ores, fluids, outputs);
        }
        inputItemTypeCount = inputs;
        outputItemTypeCount = products;
        inputItemMetaKeys = Collections.unmodifiableSet(items);
        inputOreKeys = Collections.unmodifiableSet(ores);
        inputFluidKeys = Collections.unmodifiableSet(fluids);
        outputKeys = Collections.unmodifiableSet(outputs);
        features = mask;
        lines = b.lines.toArray(new RecipeRequirement<?, ?, ?>[0]);
    }

    private static int collect(
            Object stack, HatchRole side, Set<Key> items, Set<Key> ores, Set<Key> fluids, Set<Key> outputs) {
        if (stack instanceof ItemRequirementStack) {
            List<ItemRequirementStack> alternatives = ((ItemRequirementStack) stack).alternatives();
            if (!alternatives.isEmpty()) {
                int mask = 0;
                for (ItemRequirementStack choice : alternatives) {
                    mask |= collect(choice, side, items, ores, fluids, outputs);
                }
                return mask;
            }
        } else if (!(stack instanceof FluidRequirementStack)) {
            return 0;
        }
        Key key = Key.of(stack);
        int mask = addKey(key, side, items, ores, fluids, outputs);
        if (key.kind == 2) {
            for (ItemStack member : OreDictionary.getOres((String) key.id, false)) {
                if (!member.isEmpty()) {
                    mask |= addKey(Key.of(TabularMachineSource.item(member, 1)), side, items, ores, fluids, outputs);
                }
            }
        } else if (key.kind == 1) {
            ItemRequirementStack item = (ItemRequirementStack) stack;
            for (int ore : OreDictionary.getOreIDs(new ItemStack(item.item(), 1, item.meta()))) {
                mask |= addKey(new Key(2, OreDictionary.getOreName(ore), 0, null), side, items, ores, fluids, outputs);
            }
        }
        return mask;
    }

    private static int addKey(
            Key key, HatchRole side, Set<Key> items, Set<Key> ores, Set<Key> fluids, Set<Key> outputs) {
        Set<Key> keys = side != INPUT ? outputs : key.kind == 1 ? items : key.kind == 2 ? ores : fluids;
        keys.add(key);
        if (key.tag != null) {
            keys.add(new Key(key.kind, key.id, key.meta, null));
        }
        return key.bit(side);
    }

    boolean contains(HatchRole side, Key key) {
        Set<Key> keys = side != INPUT
                ? outputKeys
                : key.kind == 1 ? inputItemMetaKeys : key.kind == 2 ? inputOreKeys : inputFluidKeys;
        if (keys.contains(key)) {
            return true;
        }
        if (key.kind != 1) {
            return false;
        }
        for (Key k : keys) {
            if (k.id == key.id
                    && (key.meta == OreDictionary.WILDCARD_VALUE || k.meta == OreDictionary.WILDCARD_VALUE)
                    && (key.tag == null || key.tag.equals(k.tag))) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return lines.length;
    }

    public RecipeRequirement<?, ?, ?> get(int i) {
        return lines[i];
    }

    public static final class Key {
        private final int kind, meta, hash;
        private final Object id;
        private final NBTTagCompound tag;

        private Key(int kind, Object id, int meta, NBTTagCompound tag) {
            this.kind = kind;
            this.id = id;
            this.meta = meta;
            this.tag = tag;
            hash = Objects.hash(kind, id, meta, tag);
        }

        public static Key of(Object stack) {
            if (stack instanceof FluidRequirementStack) {
                FluidRequirementStack f = (FluidRequirementStack) stack;
                return new Key(4, f.fluid(), 0, f.tag());
            }
            if (stack instanceof ItemRequirementStack) {
                ItemRequirementStack i = (ItemRequirementStack) stack;
                if (i.oreName() != null) {
                    return new Key(2, i.oreName(), 0, null);
                }
                if (i.item() != null) {
                    return new Key(1, i.item(), i.meta(), i.tag());
                }
            }
            throw new IllegalArgumentException("Expected a single item, ore or fluid");
        }

        int bit(HatchRole role) {
            return role == INPUT ? kind : kind << 3;
        }

        boolean matches(Object stack) {
            Key k = of(stack);
            return kind == k.kind && id.equals(k.id) && meta == k.meta && (tag == null || tag.equals(k.tag));
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof Key)) {
                return false;
            }
            Key k = (Key) other;
            return kind == k.kind && id.equals(k.id) && meta == k.meta && Objects.equals(tag, k.tag);
        }
    }

    static final class Builder implements PrototypeBuilder {
        private ResourceLocation id;
        private final ResourceLocation source;
        private final int row;
        private String mod;
        private int duration = 1;
        private long energy;
        private boolean rate, skip;
        private ModifierMode modifierMode = ModifierMode.STANDARD;
        private BitSet unmodified;

        @Override
        public void modifierMode(ModifierMode mode) {
            modifierMode = Objects.requireNonNull(mode);
        }

        @Override
        public void unmodified(RecipeRequirement<?, ?, ?> line) {
            if (unmodified == null) {
                unmodified = new BitSet();
            }
            unmodified.set(lines.size());
            add(line);
        }

        private CompiledRecipe sourceRecipe;
        private PreCheckHook preCheck;
        private List<String> tooltips;

        @Override
        public void preCheck(PreCheckHook hook, String... tooltips) {
            this.preCheck = Objects.requireNonNull(hook);
            this.tooltips = Arrays.asList(tooltips.clone());
        }

        private Consumer<NBTTagCompound> initializer;

        @Override
        public void initialData(Consumer<NBTTagCompound> value) {
            initializer = Objects.requireNonNull(value);
        }

        private java.util.Map<Integer, Double> secondary;

        @Override
        public void secondary(RecipeRequirement<?, ?, ?> line, double chance) {
            if (secondary == null) secondary = new java.util.HashMap<>();
            secondary.put(lines.size(), chance);
            add(line);
        }

        private final List<RecipeRequirement<?, ?, ?>> lines = new ArrayList<>();

        Builder(ResourceLocation source, int row) {
            this.source = source;
            this.row = row;
            id = new ResourceLocation(source.getNamespace(), source.getPath() + "/" + row);
            mod = source.getNamespace();
        }

        Builder sourceRecipe(CompiledRecipe value) {
            sourceRecipe = value;
            for (int b = 0; b < value.inputCount(); b++) {
                addBucket(value.input(b));
            }
            for (int b = 0; b < value.outputCount(); b++) {
                addBucket(value.output(b));
            }
            return this;
        }

        private void addBucket(CompiledRecipe.Bucket bucket) {
            for (int i = 0; i < bucket.size(); i++) {
                add(bucket.get(i));
            }
        }

        @Override
        public Builder recipeId(ResourceLocation value) {
            id = NamespaceAliases.normalize(value);
            return this;
        }

        @Override
        public Builder sourceMod(String value) {
            mod = Objects.requireNonNull(value);
            return this;
        }

        @Override
        public Builder duration(int ticks) {
            duration = ticks;
            return this;
        }

        @Override
        public Builder energyTotal(long amount) {
            energy = amount;
            rate = false;
            return this;
        }

        @Override
        public Builder energyPerTick(long amount) {
            energy = amount;
            rate = true;
            return this;
        }

        @Override
        public Builder add(RecipeRequirement<?, ?, ?> r) {
            lines.add(Objects.requireNonNull(r));
            return this;
        }

        @Override
        public void skip() {
            skip = true;
        }

        SharedRecipePrototype freeze() {
            if (skip) {
                return null;
            }
            if (duration < 1 || energy < 0) {
                throw new IllegalArgumentException("Invalid duration or energy in " + id);
            }
            return new SharedRecipePrototype(this);
        }
    }
}
