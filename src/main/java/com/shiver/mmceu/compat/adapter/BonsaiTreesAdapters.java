package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.PrototypeBuilder.ModifierMode;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Bonsai Trees 配方适配器：通过反射读取盆栽树种注册表并转换为可并行配方。 */
public final class BonsaiTreesAdapters implements BuiltinAdapterPlugin.Factory {
    private static final Logger LOG = LogManager.getLogger(BonsaiTreesAdapters.class);
    private static final int BASE_DURATION_TICKS = 100;
    private static final int LOG_OUTPUT_COUNT = 4;
    private static final int STICK_OUTPUT_COUNT = 8;

    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        return source(id, BonsaiTreesAdapters::trees);
    }

    static RecipeSource<?> source(ResourceLocation id, Supplier<List<Tree>> trees) {
        return new TabularMachineSource<>(id.toString(), trees, (tree, row) -> {
            // 单个不消耗树苗即可驱动整批并行配方
            row.modifierMode(ModifierMode.DURATION_ONLY)
                    .duration(BASE_DURATION_TICKS)
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.INPUT,
                            TabularMachineSource.item(tree.sapling, 1),
                            false,
                            0.0f,
                            "",
                            true,
                            false,
                            true));
            tree.products.forEach(row::output);
        });
    }

    /** 避免编译期强依赖可选模组，在每次重载时通过反射读取盆栽注册表。 */
    private static List<Tree> trees() {
        List<Tree> recipes = new ArrayList<>();
        try {
            Class<?> mod = Class.forName("org.dave.bonsaitrees.BonsaiTrees");
            Object instance = mod.getField("instance").get(null);
            Object registry =
                    instance == null ? null : mod.getField("typeRegistry").get(instance);
            if (registry == null
                    || !(registry.getClass().getMethod("getAllTypes").invoke(registry) instanceof Iterable<?> types)) {
                LOG.warn("Bonsai Trees registry unavailable");
                return recipes;
            }

            Class<?> type = Class.forName("org.dave.bonsaitrees.api.IBonsaiTreeType");
            Method getExampleStack = type.getMethod("getExampleStack");
            Method getDrops = type.getMethod("getDrops");
            Field dropStackField =
                    Class.forName("org.dave.bonsaitrees.api.TreeTypeDrop").getField("stack");

            for (Object entry : types) {
                Tree parsed = parseTree(entry, getExampleStack, getDrops, dropStackField);
                if (parsed != null) {
                    recipes.add(parsed);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Cannot read the Bonsai Trees registry", e);
        }
        return recipes;
    }

    private static Tree parseTree(Object entry, Method getExampleStack, Method getDrops, Field dropStackField) {
        try {
            if (entry == null
                    || !(getExampleStack.invoke(entry) instanceof ItemStack input)
                    || input.isEmpty()
                    || !(getDrops.invoke(entry) instanceof Iterable<?> drops)) {
                return null;
            }
            List<ItemStack> items = new ArrayList<>();
            for (Object drop : drops) {
                if (drop != null) {
                    items.add((ItemStack) dropStackField.get(drop));
                }
            }
            List<ItemStack> products = products(input, items);
            return products.isEmpty() ? null : new Tree(one(input), products);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.warn("Skipping invalid Bonsai tree type", e);
            return null;
        }
    }

    static List<ItemStack> products(ItemStack sapling, List<ItemStack> drops) {
        ItemStack log = ItemStack.EMPTY;
        List<ItemStack> extra = new ArrayList<>();

        for (ItemStack drop : drops) {
            if (drop == null || drop.isEmpty() || drop.getItem() == sapling.getItem()) {
                continue;
            }
            ResourceLocation id = drop.getItem().getRegistryName();
            String path = id == null ? "" : id.getPath();
            if (path.contains("log") || path.contains("wood")) {
                if (log.isEmpty()) {
                    log = drop.copy();
                    log.setCount(LOG_OUTPUT_COUNT);
                }
            } else if (!path.contains("stick") && !containsStack(extra, drop)) {
                extra.add(one(drop));
            }
        }

        if (log.isEmpty() || extra.isEmpty()) {
            return Collections.emptyList();
        }
        List<ItemStack> products = new ArrayList<>();
        products.add(log);
        products.add(one(sapling));
        products.add(new ItemStack(Items.STICK, STICK_OUTPUT_COUNT));
        products.addAll(extra);
        return products;
    }

    private static boolean containsStack(List<ItemStack> stacks, ItemStack candidate) {
        for (ItemStack existing : stacks) {
            if (ItemStack.areItemsEqual(existing, candidate) && ItemStack.areItemStackTagsEqual(existing, candidate)) {
                return true;
            }
        }
        return false;
    }

    private static ItemStack one(ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.setCount(1);
        return copy;
    }

    static final class Tree {
        final ItemStack sapling;
        final List<ItemStack> products;

        Tree(ItemStack sapling, List<ItemStack> products) {
            this.sapling = sapling;
            this.products = products;
        }
    }
}
