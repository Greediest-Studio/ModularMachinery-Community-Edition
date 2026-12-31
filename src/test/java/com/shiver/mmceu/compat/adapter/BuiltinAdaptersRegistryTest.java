package com.shiver.mmceu.compat.adapter;

import static org.junit.Assert.*;

import cofh.thermalexpansion.util.managers.machine.TransposerManager.TransposerRecipe;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.ParallelRecipeSolver;
import com.shiver.mmceu.recipe.RecipeInventory;
import com.shiver.mmceu.recipe.RecipeQuery;
import com.shiver.mmceu.recipe.adapter.AdapterBinding;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.AdapterRuleSpec;
import com.shiver.mmceu.recipe.adapter.RecipeAdapterEngine;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import nc.recipe.BasicRecipe;
import nc.recipe.ingredient.FluidArrayIngredient;
import nc.recipe.ingredient.FluidIngredient;
import nc.recipe.ingredient.ItemIngredient;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.Ingredient;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagString;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.oredict.OreDictionary;
import org.junit.BeforeClass;
import org.junit.Test;
import thaumcraft.api.ThaumcraftApi;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.crafting.InfusionRecipe;
import thaumcraft.api.items.ItemsTC;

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
    public void nuclearCraftUsesOneRepresentativeStackForEachIngredient() {
        var first = new FluidIngredient(new FluidStack(FluidRegistry.WATER, 250));
        var second = new FluidIngredient(new FluidStack(FluidRegistry.LAVA, 100));
        var input = new ItemIngredient(new ItemStack(Items.IRON_INGOT, 2));
        var output = new ItemIngredient(new ItemStack(Items.GOLD_INGOT));
        var recipe = new BasicRecipe(
                Collections.singletonList(new nc.recipe.ingredient.ItemArrayIngredient(input, output)),
                Collections.singletonList(new FluidArrayIngredient(first, second)),
                Collections.singletonList(new nc.recipe.ingredient.ChanceItemIngredient(output, 35)),
                Collections.singletonList(new nc.recipe.ingredient.ChanceFluidIngredient(first, 65, 1)),
                Arrays.asList(1.33d, 1d, 0d),
                false);
        for (String path : new String[] {"centrifuge", "infuser"}) {
            boolean centrifuge = path.equals("centrifuge");
            ResourceLocation id = new ResourceLocation("nuclearcraft", path);
            sources.register(NuclearCraftAdapters.machine(
                    id, () -> Collections.singletonList(recipe), centrifuge ? 60 : 160, centrifuge ? 150 : 80));
            var adapted = engine.adapt(
                    AdapterBinding.builder("machine", id.toString()).build());
            assertEquals(1, adapted.size());
            for (var row : adapted) {
                int item = types.ordinalOf(BuiltinResources.ITEM);
                int fluid = types.ordinalOf(BuiltinResources.FLUID);
                int energy = types.ordinalOf(BuiltinResources.ENERGY);
                assertEquals(centrifuge ? 80 : 160, row.durationTicks);
                assertEquals(
                        centrifuge ? 150 : 80,
                        ((EnergyRequirementStack) row.input(energy).get(0).stack).amount());
                var representative = (ItemRequirementStack) row.input(item).get(0).stack;
                assertEquals(2, representative.amount());
                assertSame(Items.IRON_INGOT, representative.item());
                assertTrue(representative.alternatives().isEmpty());
                assertEquals(.35f, row.output(item).get(0).chance, 0);
                assertEquals(.65f, row.output(fluid).get(0).chance, 0);
                assertEquals(1, ((ItemRequirementStack) row.output(item).get(0).stack).amount());
                assertEquals(250, ((FluidRequirementStack) row.output(fluid).get(0).stack).amount());
                assertEquals(250, ((FluidRequirementStack) row.input(fluid).get(0).stack).amount());
            }
        }
    }

    @Test
    public void transposerExcludesAllAmbiguousInputsButPreservesSingleFluidRecords() {
        var water = new FluidStack(FluidRegistry.WATER, 250);
        var lava = new FluidStack(FluidRegistry.LAVA, 250);
        var input = new ItemStack(Items.IRON_INGOT);
        var output = new ItemStack(Items.GOLD_INGOT);
        var first = new TransposerRecipe(input, output, water, 100, 100);
        var other = new TransposerRecipe(input, output, lava, 100, 100);
        var different = input.copy();
        different.setTagInfo("kind", new NBTTagString("second"));
        var tagged = new TransposerRecipe(different, output.copy(), water.copy(), 200, 100);
        var more = new TransposerRecipe(
                different.copy(), output.copy(), new FluidStack(FluidRegistry.WATER, 500), 200, 100);
        var entries = ThermalExpansionAdapters.fills(new TransposerRecipe[] {
            null,
            first,
            tagged,
            other,
            more,
            new TransposerRecipe(new ItemStack(Items.BOWL), new ItemStack(Items.MUSHROOM_STEW), water, 100, 100),
            new TransposerRecipe(new ItemStack(Items.GLASS_BOTTLE), new ItemStack(Items.POTIONITEM), water, 100, 100)
        });
        assertEquals(Arrays.asList(tagged, more), new java.util.ArrayList<>(entries));
        assertTrue(ThermalExpansionAdapters.fills(null).isEmpty());
        water = water.copy();
        water.tag = new NBTTagCompound();
        water.tag.setInteger("variant", 1);
        var invalid = new TransposerRecipe(input, ItemStack.EMPTY, water, 200, 100);
        assertTrue(ThermalExpansionAdapters.fills(new TransposerRecipe[] {first, invalid})
                .isEmpty());
    }

    @Test
    public void registryContainsExactlyTheSupportedIdentifiers() {
        Set<ResourceLocation> expected = new HashSet<>();
        ids(expected, "minecraft", "furnace");
        ids(expected, "bonsaitrees", "bonsai");
        ids(expected, "enderio", "alloy_smelter");
        ids(
                expected,
                "thermalexpansion",
                "transposer pulverizer centrifuge compactor_plate compactor_gear crucible insolator insolator_tree");
        ids(
                expected,
                "nuclearcraft",
                "alloy_furnace centrifuge chemical_reactor electrolyzer infuser ingot_former melter separator");
        ids(expected, "ic2", "te_compressor te_macerator");
        ids(expected, "tconstruct", "smeltery_alloy");
        ids(expected, "thaumcraft", "infusion_matrix infusion_matrix_research crucible");
        new BuiltinAdapterPlugin(mod -> true).register(sources, types);
        assertEquals(25, sources.ids().size());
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
                assertEquals(20, ((EnergyRequirementStack) energy.stack).amount());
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
                        types, binding.machine, Collections.singletonList(recipe));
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
        assertEquals(Collections.singleton(new ResourceLocation("minecraft:furnace")), sources.ids());
    }

    @Test
    public void bonsaiKeepsOnlyFirstLogAndUniqueNonStickExtrasWithoutMutatingDrops() {
        ItemStack log = new ItemStack(net.minecraft.init.Blocks.LOG, 2);
        ItemStack apple = new ItemStack(Items.APPLE, 4);
        var sapling = new ItemStack(net.minecraft.init.Blocks.SAPLING, 4, 1);
        var tagged = apple.copy();
        tagged.setTagInfo("variant", new NBTTagString("fruit"));
        var drops = BonsaiTreesAdapters.products(
                sapling,
                Arrays.asList(
                        apple,
                        log,
                        new ItemStack(Items.STICK),
                        new ItemStack(net.minecraft.init.Blocks.LOG2),
                        apple.copy(),
                        new ItemStack(net.minecraft.init.Blocks.SAPLING),
                        tagged));
        assertEquals(5, drops.size());
        assertEquals(4, drops.get(0).getCount());
        assertSame(log.getItem(), drops.get(0).getItem());
        assertTrue(ItemStack.areItemsEqual(sapling, drops.get(1)));
        assertEquals(1, drops.get(1).getCount());
        assertSame(Items.STICK, drops.get(2).getItem());
        assertEquals(8, drops.get(2).getCount());
        assertSame(Items.APPLE, drops.get(3).getItem());
        assertEquals(1, drops.get(3).getCount());
        assertTrue(ItemStack.areItemStackTagsEqual(tagged, drops.get(4)));
        assertEquals(2, log.getCount());
        assertEquals(4, apple.getCount());
        assertEquals(4, sapling.getCount());
        assertTrue(BonsaiTreesAdapters.products(sapling, Arrays.asList(log, sapling))
                .isEmpty());
        assertTrue(BonsaiTreesAdapters.products(sapling, Arrays.asList(apple)).isEmpty());
        sources.register(BonsaiTreesAdapters.source(
                new ResourceLocation("bonsaitrees:bonsai"),
                () -> Collections.singletonList(new BonsaiTreesAdapters.Tree(sapling, drops))));
        var compiled = engine.adapt(
                        AdapterBinding.builder("machine", "bonsaitrees:bonsai").build())
                .get(0);
        assertEquals(100, compiled.durationTicks);
        var seed = compiled.input(types.ordinalOf(BuiltinResources.ITEM)).get(0);
        assertTrue(seed.fixedAmount);
        var adjusted = engine.adapt(AdapterBinding.builder("machine", "bonsaitrees:bonsai")
                        .global(AdapterRuleSpec.builder()
                                .modify(BuiltinResources.ITEM.id(), true, 1, false, true)
                                .modify(BuiltinResources.ITEM.id(), true, 2, true, false)
                                .modify(new ResourceLocation("mmceu:duration"), true, .5f, true, false)
                                .build())
                        .build())
                .get(0);
        assertEquals(50, adjusted.durationTicks);
        assertEquals(0, adjusted.input(0).get(0).chance, 0);
        assertEquals(1, ((ItemRequirementStack) adjusted.input(0).get(0).stack).amount());
        assertEquals(0, seed.chance, 0);
        assertEquals(1, ((ItemRequirementStack) seed.stack).amount());
        var input = new FlatItemStorage(1);
        var output = new FlatItemStorage(8);
        var inventory = new RecipeInventory.Builder(types)
                .add(BuiltinResources.ITEM, HatchRole.INPUT, "", 0, input)
                .add(BuiltinResources.ITEM, HatchRole.OUTPUT, "", 0, output)
                .build();
        var query = new RecipeQuery(
                inventory,
                0,
                0,
                new ModifierLedger(types.size(), () -> {}).resolved(),
                4,
                false,
                ConditionContext.EMPTY);
        var solver = new ParallelRecipeSolver();
        assertNull(solver.solve(compiled, query));
        sapling.setCount(1);
        input.setStackInSlot(0, sapling);
        var match = solver.solve(compiled, query);
        assertNotNull(match);
        assertEquals(4, match.parallel);
        var execution = match.execution();
        assertTrue(execution.start());
        assertTrue(execution.finish(inventory));
        assertEquals(1, input.getStackInSlot(0).getCount());
        assertEquals(16, output.countItemMeta(log.getItem(), 0));
        assertEquals(4, output.countItemMeta(sapling.getItem(), 1));
        assertEquals(32, output.countItemMeta(Items.STICK, 0));
        assertEquals(8, output.countItemMeta(Items.APPLE, 0));
    }

    @Test
    public void researchAndCrucibleRecipesPreserveTagsAndAllowModifiers() {
        var registry = ThaumcraftApi.getCraftingRecipes();
        ResourceLocation matrix = new ResourceLocation("mmceu:test_research");
        ResourceLocation pot = new ResourceLocation("mmceu:test_crucible");
        ItemStack core = new ItemStack(Items.IRON_INGOT);
        core.setTagInfo("core", new NBTTagString("yes"));
        ItemStack rune = new ItemStack(Items.GOLD_INGOT);
        rune.setTagInfo("rune", new NBTTagString("yes"));
        var original = registry.put(
                matrix, new InfusionRecipe("TEST", new ItemStack(Items.DIAMOND), 0, new AspectList(), core, rune));
        var old = registry.put(
                pot,
                new thaumcraft.api.crafting.CrucibleRecipe(
                        "",
                        new ItemStack(Items.EMERALD),
                        rune,
                        new AspectList().add(thaumcraft.api.aspects.Aspect.AIR, 3)));
        try {
            new BuiltinAdapterPlugin("thaumcraft"::equals).register(sources, types);
            var binding = AdapterBinding.builder("machine", "thaumcraft:infusion_matrix_research")
                    .global(com.shiver.mmceu.recipe.adapter.AdapterRuleSpec.builder()
                            .modify(new ResourceLocation("mmceu:duration"), true, 0.5f, true, false)
                            .tooltips(Arrays.asList("additional"))
                            .build())
                    .build();
            var recipe = engine.adapt(binding).get(0);
            assertEquals(40, recipe.durationTicks);
            assertNotNull(recipe.preCheck);
            assertEquals(Arrays.asList("tooltip.mmceu.tc6.need_research", "TEST", "additional"), recipe.tooltips);
            var crucible = engine.adapt(AdapterBinding.builder("machine", "thaumcraft:crucible")
                            .build())
                    .get(0);
            assertEquals(40, crucible.durationTicks);
            assertEquals(2, crucible.inputCount());
            assertEquals(1, crucible.input(0).size());
            assertEquals(1, crucible.output(0).size());
            for (String id : new String[] {"thaumcraft:crucible", "thaumcraft:infusion_matrix_research"}) {
                for (var target : Arrays.asList(BuiltinResources.ITEM.id(), new ResourceLocation("mmceu:duration"))) {
                    var zero = AdapterRuleSpec.builder()
                            .modify(target, true, 0, true, false)
                            .build();
                    assertTrue(engine.adapt(AdapterBinding.builder("machine", id)
                                    .global(zero)
                                    .build())
                            .isEmpty());
                }
            }
            var resized = engine.adapt(AdapterBinding.builder("machine", "thaumcraft:infusion_matrix_research")
                            .global(AdapterRuleSpec.builder()
                                    .modify(BuiltinResources.ITEM.id(), true, 3, true, false)
                                    .build())
                            .build())
                    .get(0);
            for (int i = 0; i < 2; i++) {
                var stack = (ItemRequirementStack) resized.input(0).get(i).stack;
                assertEquals(stack.item() == core.getItem() ? 3 : 1, stack.amount());
            }
            assertNull(crucible.preCheck);
            for (int i = 0; i < 2; i++) {
                var stack = (ItemRequirementStack) recipe.input(0).get(i).stack;
                ItemStack expected = stack.item() == core.getItem() ? core : rune;
                assertTrue(stack.matches(expected));
                assertFalse(stack.matches(new ItemStack(expected.getItem())));
                expected.getTagCompound().setString("extra", "unrelated");
                assertFalse(stack.tag().hasKey("extra"));
            }
        } finally {
            if (original == null) registry.remove(matrix);
            else registry.put(matrix, original);
            if (old == null) registry.remove(pot);
            else registry.put(pot, old);
        }
    }

    @Test
    public void crucibleAndInfusionPreserveSourceOrderWithOppositePriorities() {
        var registry = ThaumcraftApi.getCraftingRecipes();
        var ids = new java.util.ArrayList<ResourceLocation>();
        try {
            for (int i = 0; i < 12; i++) {
                var pot = new ResourceLocation("mmceu:test_pot_" + i);
                var matrix = new ResourceLocation("mmceu:test_matrix_" + i);
                ids.add(pot);
                ids.add(matrix);
                registry.put(
                        pot,
                        new thaumcraft.api.crafting.CrucibleRecipe(
                                "",
                                new ItemStack(Items.GOLD_INGOT),
                                new ItemStack(Items.IRON_INGOT),
                                new AspectList()));
                registry.put(
                        matrix,
                        new InfusionRecipe(
                                "",
                                new ItemStack(Items.GOLD_INGOT),
                                0,
                                new AspectList(),
                                new ItemStack(Items.IRON_INGOT)));
            }
            new BuiltinAdapterPlugin("thaumcraft"::equals).register(sources, types);
            var pots = engine.adapt(
                    AdapterBinding.builder("machine", "thaumcraft:crucible").build());
            var matrices = engine.adapt(AdapterBinding.builder("machine", "thaumcraft:infusion_matrix_research")
                    .build());
            assertEquals(12, pots.size());
            assertEquals(12, matrices.size());
            for (int i = 0; i < 12; i++) {
                assertEquals(Integer.MAX_VALUE - i, pots.get(i).priority);
                assertEquals(i, matrices.get(i).priority);
            }
        } finally {
            ids.forEach(registry::remove);
        }
    }

    @Test
    public void researchInfusionEmitsAllTaggedCoresAndReturnsPristinePearls() {
        var id = new ResourceLocation("mmceu:test_research_nbt");
        var registry = ThaumcraftApi.getCraftingRecipes();
        var original = registry.get(id);
        var pearl = ItemsTC.primordialPearl;
        try {
            ItemsTC.primordialPearl = Items.DYE;
            var core = new ItemStack(Items.IRON_INGOT);
            var cores = Ingredient.fromStacks(core, new ItemStack(Items.DYE, 1, 0));
            var tag = new Object[] {"infused", new NBTTagString("test")};
            registry.put(
                    id,
                    new InfusionRecipe(
                            "",
                            tag,
                            2,
                            new AspectList(),
                            core,
                            new ItemStack(Items.DYE, 2, 0),
                            new ItemStack(Items.DYE, 1, 1)) {
                        @Override
                        public Ingredient getRecipeInput() {
                            return cores;
                        }
                    });
            new BuiltinAdapterPlugin("thaumcraft"::equals).register(sources, types);
            var binding = AdapterBinding.builder("machine", "thaumcraft:infusion_matrix_research")
                    .build();
            var recipes = engine.adapt(binding);
            assertEquals(1, recipes.size());
            var recipe = recipes.get(0);
            assertEquals(2000, recipe.durationTicks);
            assertNull(recipe.preCheck);
            assertFalse(core.hasTagCompound());
            int alternatives = 0;
            for (int i = 0; i < recipe.input(0).size(); i++) {
                var input = (ItemRequirementStack) recipe.input(0).get(i).stack;
                if (!input.alternatives().isEmpty()) {
                    assertTrue(input.matches(core));
                    assertTrue(input.matches(new ItemStack(Items.DYE, 1, 0)));
                    alternatives += input.alternatives().size();
                }
            }
            assertEquals(2, alternatives);
            assertEquals(3, recipe.output(0).size());
            int tagged = 0;
            for (int i = 0; i < 3; i++) {
                var line = (ItemRequirementStack) recipe.output(0).get(i).stack;
                if (line.tag() == null) {
                    assertEquals(3, line.amount());
                    assertSame(Items.DYE, line.item());
                    assertEquals(1, line.output(1).getMetadata());
                } else {
                    assertEquals("test", line.tag().getString("infused"));
                    tagged++;
                }
            }
            assertEquals(2, tagged);
        } finally {
            ItemsTC.primordialPearl = pearl;
            if (original == null) registry.remove(id);
            else registry.put(id, original);
        }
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
