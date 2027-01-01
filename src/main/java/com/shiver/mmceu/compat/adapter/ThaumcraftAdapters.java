package com.shiver.mmceu.compat.adapter;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.PrototypeBuilder.ModifierMode;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.RecipeSource;
import com.shiver.mmceu.compat.magic.thaumcraft.AspectResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.recipe.adapter.TabularMachineSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTBase;
import net.minecraft.util.ResourceLocation;
import thaumcraft.api.ThaumcraftApi;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.capabilities.ThaumcraftCapabilities;
import thaumcraft.api.crafting.CrucibleRecipe;
import thaumcraft.api.crafting.InfusionRecipe;
import thaumcraft.api.items.ItemsTC;

public final class ThaumcraftAdapters implements BuiltinAdapterPlugin.Factory {
    @Override
    public RecipeSource<?> create(ResourceLocation id, ResourceTypeRegistry types) {
        if (types.ordinalOf(AspectResourceType.INSTANCE) < 0) {
            types.register(AspectResourceType.INSTANCE);
        }
        if ("crucible".equals(id.getPath())) {
            return crucible(id);
        }
        if ("infusion_matrix_research".equals(id.getPath())) {
            return researchMatrix(id);
        }
        return new TabularMachineSource<>(id.toString(), ThaumcraftAdapters::recipes, (r, row) -> {
            int duration = r.recipe.instability <= 0
                    ? 300
                    : (int) Math.min(Integer.MAX_VALUE, (long) r.recipe.instability * 1000);
            row.adaptedPrefix("auto_infusion")
                    .id(r.id)
                    .duration(duration)
                    .choices(Arrays.asList(r.core), 1)
                    .output(r.output);
            r.recipe.getComponents().forEach(i -> row.choices(Arrays.asList(i.getMatchingStacks()), 1));
            aspects(row, r.recipe.getAspects());
        });
    }

    private static RecipeSource<?> researchMatrix(ResourceLocation id) {
        return new TabularMachineSource<>(
                id.toString(), () -> ThaumcraftApi.getCraftingRecipes().entrySet(), (entry, row) -> {
                    if (!(entry.getValue() instanceof InfusionRecipe recipe)
                            || recipe.getRecipeInput() == null
                            || recipe.recipeOutput == null) {
                        return;
                    }
                    var config = MMCEUConfig.current.adapters;
                    int ticks = recipe.instability == 0
                            ? config.infusionMatrixTime
                            : recipe.instability * config.infusionMatrixTimeMul;
                    if (ticks <= 0) {
                        return;
                    }

                    ItemStack[] cores = recipe.getRecipeInput().getMatchingStacks();
                    row.priority(row.index())
                            .modifierMode(ModifierMode.REQUIRE_POSITIVE_INPUT_AND_OUTPUT)
                            .id(entry.getKey())
                            .duration(ticks)
                            .choices(Arrays.asList(cores), 1);

                    int pearls = pearlCount(cores);
                    for (var ingredient : recipe.getComponents()) {
                        if (ingredient == null) {
                            continue;
                        }
                        ItemStack[] matches = ingredient.getMatchingStacks();
                        if (matches.length == 0) {
                            continue;
                        }
                        component(row, matches);
                        pearls += pearlCount(matches);
                    }
                    aspects(row, recipe.getAspects());
                    addResearchOutputs(row, recipe, cores, pearls);

                    String researchKey = recipe.getResearch();
                    if (researchKey != null && !researchKey.isEmpty()) {
                        row.preCheck(
                                ctx -> {
                                    if (!(ctx.machine() instanceof TileController tile)
                                            || !completed(tile, researchKey)) {
                                        ctx.cancel("tooltip.mmceu.tc6.need_research");
                                    }
                                },
                                "tooltip.mmceu.tc6.need_research",
                                researchKey);
                    }
                });
    }

    private static void addResearchOutputs(
            TabularMachineSource.Row row, InfusionRecipe recipe, ItemStack[] cores, int pearls) {
        if (recipe.recipeOutput instanceof ItemStack product) {
            row.output(product);
        } else if (recipe.recipeOutput instanceof Object[] data
                && data.length == 2
                && data[0] instanceof String tag
                && data[1] instanceof NBTBase value) {
            // 兼容 WhimCraft：在单条配方中一并输出所有附带 NBT 标签的中心物品
            for (ItemStack core : cores) {
                if (core == null || core.isEmpty()) {
                    continue;
                }
                ItemStack result = core.copy();
                result.setTagInfo(tag, value.copy());
                row.unmodified(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.OUTPUT, TabularMachineSource.item(result, result.getCount())));
            }
        }
        if (pearls > 0) {
            row.output(new ItemStack(ItemsTC.primordialPearl, pearls, 1));
        }
    }

    private static void component(TabularMachineSource.Row row, ItemStack[] matches) {
        List<ItemRequirementStack> choices = new ArrayList<>();
        for (ItemStack stack : matches) {
            if (stack != null && !stack.isEmpty()) {
                choices.add(TabularMachineSource.item(stack, stack.getCount()));
            }
        }
        if (choices.isEmpty()) {
            return;
        }
        long amount = choices.get(0).amount();
        var ingredient = choices.size() == 1 ? choices.get(0) : new ItemRequirementStack(choices, amount);
        if (choices.stream().anyMatch(c -> c.amount() != amount)) {
            ingredient = ingredient.withSpec(
                    new ItemSpec(null, amount, amount, 0, 1, null, Collections.emptyList(), null, true, false, false));
        }
        row.unmodified(new RecipeRequirement<>(BuiltinResources.ITEM, HatchRole.INPUT, ingredient));
    }

    private static int pearlCount(ItemStack[] choices) {
        if (ItemsTC.primordialPearl == null) {
            return 0;
        }
        int count = 0;
        for (ItemStack stack : choices) {
            if (stack != null
                    && !stack.isEmpty()
                    && stack.getItem() == ItemsTC.primordialPearl
                    && stack.getMetadata() == 0) {
                count += stack.getCount();
            }
        }
        return count;
    }

    private static boolean completed(TileController tile, String key) {
        if (tile.ownerUuid() == null || tile.getWorld() == null) {
            return false;
        }
        var server = tile.getWorld().getMinecraftServer();
        if (server == null) {
            return false;
        }
        var owner = server.getPlayerList().getPlayerByUUID(tile.ownerUuid());
        return owner != null && ThaumcraftCapabilities.knowsResearch(owner, key);
    }

    private static RecipeSource<?> crucible(ResourceLocation id) {
        return new TabularMachineSource<>(
                id.toString(), () -> ThaumcraftApi.getCraftingRecipes().entrySet(), (entry, row) -> {
                    if (!(entry.getValue() instanceof CrucibleRecipe recipe)
                            || recipe.getCatalyst() == null
                            || recipe.getRecipeOutput() == null
                            || recipe.getRecipeOutput().isEmpty()) {
                        return;
                    }
                    ItemStack[] catalysts = recipe.getCatalyst().getMatchingStacks();
                    if (catalysts == null
                            || catalysts.length == 0
                            || catalysts[0] == null
                            || "1xitem.nugget@9".equals(catalysts[0].toString())) {
                        return;
                    }
                    row.priority(Integer.MAX_VALUE - row.index())
                            .modifierMode(ModifierMode.REQUIRE_POSITIVE_INPUT)
                            .id(entry.getKey())
                            .duration(MMCEUConfig.current.adapters.crucibleTime)
                            .choices(Arrays.asList(catalysts), 1)
                            .output(recipe.getRecipeOutput());
                    aspects(row, recipe.getAspects());
                });
    }

    private static void aspects(TabularMachineSource.Row row, AspectList list) {
        list.aspects.forEach((aspect, amount) -> {
            if (amount > 0) {
                row.add(new RecipeRequirement<>(
                        AspectResourceType.INSTANCE, HatchRole.INPUT, new AspectResourceType.Cost(aspect, amount)));
            }
        });
    }

    private static List<Infusion> recipes() {
        List<Infusion> rows = new ArrayList<>();
        ThaumcraftApi.getCraftingRecipes().forEach((id, entry) -> {
            if (!(entry instanceof InfusionRecipe recipe) || recipe.getRecipeInput() == null) {
                return;
            }
            ItemStack[] cores = recipe.getRecipeInput().getMatchingStacks();
            if (recipe.recipeOutput instanceof ItemStack product) {
                rows.add(new Infusion(id, recipe, cores, product));
            } else if (recipe.recipeOutput instanceof Object[] data
                    && data.length == 2
                    && data[0] instanceof String tag
                    && data[1] instanceof NBTBase value) {
                for (int i = 0; i < cores.length; i++) {
                    ItemStack result = cores[i].copy();
                    if (result.isEmpty()) {
                        continue;
                    }
                    result.setCount(1);
                    result.setTagInfo(tag, value.copy());
                    rows.add(new Infusion(
                            new ResourceLocation(id.getNamespace(), id.getPath() + "/core/" + i),
                            recipe,
                            new ItemStack[] {cores[i]},
                            result));
                }
            }
        });
        return rows;
    }

    private static final class Infusion {
        final ResourceLocation id;
        final InfusionRecipe recipe;
        final ItemStack[] core;
        final ItemStack output;

        Infusion(ResourceLocation id, InfusionRecipe recipe, ItemStack[] core, ItemStack output) {
            this.id = id;
            this.recipe = recipe;
            this.core = core;
            this.output = output;
        }
    }
}
