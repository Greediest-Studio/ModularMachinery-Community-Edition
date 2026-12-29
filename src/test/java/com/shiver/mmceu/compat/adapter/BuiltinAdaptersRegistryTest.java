package com.shiver.mmceu.compat.adapter;

import static org.junit.Assert.*;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.AdapterBinding;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.RecipeAdapterEngine;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.ThaumcraftApi;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.crafting.InfusionRecipe;

public class BuiltinAdaptersRegistryTest {
    private final ResourceTypeRegistry types = new ResourceTypeRegistry();
    private final AdapterRegistry sources = new AdapterRegistry();
    private final RecipeAdapterEngine engine = new RecipeAdapterEngine(types, sources);

    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    public BuiltinAdaptersRegistryTest() {
        BuiltinResources.registerAll(types);
    }

    private static void ids(Set<ResourceLocation> result, String mod, String paths) {
        for (String path : paths.split(" ")) {
            result.add(new ResourceLocation(mod, path));
        }
    }

    @Test
    public void registryContainsExactlyTheSupportedIdentifiers() {
        Set<ResourceLocation> expected = new HashSet<>();
        ids(expected, "minecraft", "furnace");
        ids(expected, "enderio", "alloy_smelter");
        ids(
                expected,
                "thermalexpansion",
                "pulverizer centrifuge compactor_plate compactor_gear crucible insolator insolator_tree");
        ids(
                expected,
                "nuclearcraft",
                "alloy_furnace centrifuge chemical_reactor electrolyzer infuser ingot_former melter separator");
        ids(expected, "ic2", "te_compressor te_macerator");
        ids(expected, "tconstruct", "smeltery_alloy");
        ids(expected, "thaumcraft", "infusion_matrix");
        new BuiltinAdapterPlugin(mod -> true).register(sources, types);
        assertEquals(21, sources.ids().size());
        assertEquals(expected, sources.ids());
        assertThrows(IllegalArgumentException.class, () -> sources.get("ic2:compressor"));
        assertThrows(IllegalArgumentException.class, () -> sources.get("draconicevolution:fusion_craft_draconic"));
        for (String removed : new String[] {
            "dragonresearch:fusion_crafting",
            "tconstruct:smeltery_melting",
            "draconicevolution:fusion_crafting_basic",
            "draconicevolution:fusion_crafting_wyvern",
            "draconicevolution:fusion_crafting_awakened",
            "draconicevolution:fusion_crafting_chaotic"
        }) {
            assertThrows(IllegalArgumentException.class, () -> sources.get(removed));
        }
    }

    @Test
    public void furnaceExpandsSubtypesWithoutShadowingOverridesAndKeepsExperienceThroughCopyAndReload() {
        new BuiltinAdapterPlugin(mod -> false).register(sources, types);
        var furnace = FurnaceRecipes.instance();
        var table = furnace.getSmeltingList();
        ItemStack wildcard = new ItemStack(Items.DYE, 2, OreDictionary.WILDCARD_VALUE);
        ItemStack exact = new ItemStack(Items.DYE, 1, 4);
        NBTTagCompound sample = new NBTTagCompound();
        sample.setString("sample", "ignored");
        wildcard.setTagCompound(sample);
        ItemStack output = new ItemStack(Items.IRON_INGOT, 3);
        NBTTagCompound product = new NBTTagCompound();
        product.setString("grade", "retained");
        output.setTagCompound(product);
        ItemStack tool = new ItemStack(Items.DIAMOND_PICKAXE, 1, OreDictionary.WILDCARD_VALUE);
        var binding = AdapterBinding.builder("mmceu:kiln", "minecraft:furnace").build();
        try {
            table.put(wildcard, output);
            table.put(exact, new ItemStack(Items.GOLD_INGOT));
            table.put(tool, new ItemStack(Items.EMERALD));
            var recipes = engine.adapt(binding);
            Set<ResourceLocation> ids = new HashSet<>();
            int dye = 0, tools = 0;
            for (var recipe : recipes) {
                assertTrue(ids.add(recipe.id));
                assertEquals(120, recipe.durationTicks);
                assertFalse(recipe.hasPreCheckMutator);
                var input = (ItemRequirementStack) recipe.input(0).get(0).stack;
                var energy = recipe.input(1).get(0);
                assertTrue(energy.perTick);
                assertEquals(20, ((com.shiver.mmceu.hatch.resource.EnergyRequirementStack) energy.stack).amount());
                if (input.item() == Items.DIAMOND_PICKAXE) {
                    assertTrue(input.matches(new ItemStack(Items.DIAMOND_PICKAXE, 1, 70)));
                    tools++;
                }
                if (input.item() != Items.DYE) continue;
                dye++;
                var result = (ItemRequirementStack) recipe.output(0).get(0).stack;
                assertTrue(input.matches(new ItemStack(Items.DYE, 1, input.meta())));
                if (input.meta() == 4) {
                    assertSame(Items.GOLD_INGOT, result.item());
                    continue;
                }
                assertEquals(2, input.amount());
                assertEquals(3, result.amount());
                assertEquals(product, result.tag());
                float xp = furnace.getSmeltingExperience(output);
                assertTrue(recipe.initialData().hasKey("experience", 5));
                assertEquals(xp, recipe.initialData().getFloat("experience"), 0);
                var book = new com.shiver.mmceu.recipe.CompiledRecipeBook(
                        types, binding.machine, java.util.Collections.singletonList(recipe));
                var copies = engine.adapt(
                        AdapterBinding.builder("mmceu:second", "mmceu:kiln").build(),
                        engine.prototypesFromMachine(binding.machine, book));
                assertEquals(xp, copies.get(0).initialData().getFloat("experience"), 0);
            }
            assertEquals(16, dye);
            assertEquals(1, tools);
            table.remove(tool);
            engine.beginReload();
            assertEquals(recipes.size() - 1, engine.adapt(binding).size());
        } finally {
            table.remove(tool);
            table.remove(exact);
            table.remove(wildcard);
        }
    }

    @Test
    public void noFusionApiNeededForDragonResearch() {
        ClassLoader forbid = new ClassLoader(null) {
            @Override
            public Class<?> loadClass(String name) {
                throw new AssertionError(name);
            }
        };
        new BuiltinAdapterPlugin("dragonresearch"::equals, forbid).register(sources, types);
        assertEquals(java.util.Collections.singleton(new ResourceLocation("minecraft:furnace")), sources.ids());
    }

    @Test
    public void infusionNbtChangesOnlyTheSuppliedCoreWhileFixedProductsAcceptBothCores() {
        ResourceLocation id = new ResourceLocation("mmceu", "test_core_recipe");
        ResourceLocation source = new ResourceLocation("thaumcraft", "infusion_matrix");
        Ingredient cores = Ingredient.fromStacks(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.GOLD_INGOT));
        var registry = ThaumcraftApi.getCraftingRecipes();
        var original = registry.get(id);
        try {
            for (boolean fixed : new boolean[] {false, true}) {
                Object result =
                        fixed ? new ItemStack(Items.DIAMOND, 2) : new Object[] {"imbued", new NBTTagString("yes")};
                registry.put(id, new InfusionRecipe("", result, 1, new AspectList(), new ItemStack(Items.IRON_INGOT)) {
                    @Override
                    public Ingredient getRecipeInput() {
                        return cores;
                    }
                });
                AdapterRegistry adapters = new AdapterRegistry();
                adapters.register(new ThaumcraftAdapters().create(source, types));
                var recipes = new RecipeAdapterEngine(types, adapters)
                        .adapt(AdapterBinding.builder("machine", source.toString())
                                .build());
                assertEquals(fixed ? 1 : 2, recipes.size());
                Set<net.minecraft.item.Item> seen = new HashSet<>();
                for (var r : recipes) {
                    assertEquals(1, r.output(0).size());
                    ItemRequirementStack input =
                            (ItemRequirementStack) r.input(0).get(0).stack;
                    ItemRequirementStack output =
                            (ItemRequirementStack) r.output(0).get(0).stack;
                    if (fixed) {
                        assertEquals(2, input.alternatives().size());
                        assertSame(Items.DIAMOND, output.item());
                        assertEquals(2, output.amount());
                    } else {
                        assertSame(input.item(), output.item());
                        assertEquals(1, output.amount());
                        assertEquals("yes", output.output(1).getTagCompound().getString("imbued"));
                        seen.add(input.item());
                    }
                }
                if (!fixed) assertEquals(new HashSet<>(Arrays.asList(Items.IRON_INGOT, Items.GOLD_INGOT)), seen);
            }
        } finally {
            if (original == null) registry.remove(id);
            else registry.put(id, original);
        }
    }
}
