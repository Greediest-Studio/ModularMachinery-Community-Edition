package com.shiver.mmceu.compat.adapter;

import static org.junit.Assert.*;

import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.adapter.ParameterizedFusionSource;
import com.shiver.mmceu.recipe.adapter.RecipeAdapterEngine;
import com.shiver.mmceu.recipe.adapter.SharedRecipePrototype;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.util.ResourceLocation;
import org.junit.BeforeClass;
import org.junit.Test;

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
    public void registryContainsExactlyTheLegacyIdentifiers() {
        Set<ResourceLocation> expected = new HashSet<>();
        ids(expected, "minecraft", "furnace");
        ids(
                expected,
                "draconicevolution",
                "fusion_crafting_basic fusion_crafting_wyvern fusion_crafting_awakened fusion_crafting_chaotic");
        ids(expected, "dragonresearch", "fusion_crafting");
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
        ids(expected, "tconstruct", "smeltery_alloy smeltery_melting");
        ids(expected, "thaumcraft", "infusion_matrix");
        new BuiltinAdapterPlugin(mod -> true).register(sources, types);
        assertEquals(27, sources.ids().size());
        assertEquals(expected, sources.ids());
        assertThrows(IllegalArgumentException.class, () -> sources.get("ic2:compressor"));
        assertThrows(IllegalArgumentException.class, () -> sources.get("draconicevolution:fusion_craft_draconic"));
        assertThrows(IllegalArgumentException.class, () -> sources.register(new VanillaFurnaceAdapter()));
    }

    @Test
    public void absentModsCannotResolveClassesAndVanillaReadsTheRealTable() {
        ClassLoader forbid = new ClassLoader(null) {
            @Override
            public Class<?> loadClass(String name) {
                throw new AssertionError(name);
            }
        };
        new BuiltinAdapterPlugin(mod -> false, forbid, null).register(sources, types);
        ResourceLocation id = new ResourceLocation("minecraft:furnace");
        assertEquals(Collections.singleton(id), sources.ids());
        assertSame(sources.get(id), sources.get(id));
        assertFalse(FurnaceRecipes.instance().getSmeltingList().isEmpty());
        List<SharedRecipePrototype> rows = engine.prototypes(id);
        assertFalse(rows.isEmpty());
        for (SharedRecipePrototype p : rows) {
            ItemRequirementStack in = (ItemRequirementStack) p.get(0).stack;
            ItemRequirementStack out = (ItemRequirementStack) p.get(1).stack;
            ItemStack input = new ItemStack(in.item(), (int) in.amount(), in.meta());
            input.setTagCompound(in.tag());
            ItemStack expected = FurnaceRecipes.instance().getSmeltingResult(input);
            assertSame(expected.getItem(), out.item());
            assertEquals(expected.getMetadata(), out.meta());
            assertEquals(expected.getCount(), out.amount());
            assertEquals(120, p.baseDuration);
            assertEquals(20, p.baseEnergyPerTick);
            assertEquals(2400, p.baseEnergyTotal);
        }
        System.out.println("Verified furnace rows=" + rows.size());
    }

    private static ParameterizedFusionSource<Integer> fusion(String id, int tier) {
        return new ParameterizedFusionSource<>(
                id,
                tier,
                () -> Arrays.asList(0, 1, 2, 3),
                i -> i,
                i -> new ItemStack(Items.DIAMOND),
                "catalyst",
                (i, row) -> row.input(new ItemStack(Items.REDSTONE)),
                i -> new ItemStack(Items.DYE, 1, i),
                i -> 1001L + i,
                i -> 20 + i);
    }

    @Test
    public void tiersAreDisjointAndPreserveExactTotalEnergy() {
        for (int i = 0; i < 4; i++) {
            ParameterizedFusionSource<Integer> source = fusion("test:tier_" + i, i);
            sources.register(source);
            List<SharedRecipePrototype> rows = engine.prototypes(source.id());
            assertEquals(1, rows.size());
            SharedRecipePrototype p = rows.get(0);
            assertEquals(i, ((ItemRequirementStack) p.get(2).stack).meta());
            assertEquals("catalyst", p.get(0).selectorTag);
            assertEquals(1001 + i, p.baseEnergyTotal);
            assertEquals(20 + i, p.baseDuration);
            assertFalse(p.get(3).perTick);
        }
    }

    @Test
    public void independentDragonResearchProviderIsLazyAndDoesNotRequireDE() {
        AtomicInteger calls = new AtomicInteger();
        String id = "dragonresearch:fusion_crafting";
        new BuiltinAdapterPlugin("dragonresearch"::equals, getClass().getClassLoader(), () -> {
                    calls.incrementAndGet();
                    return fusion(id, -1);
                })
                .register(sources, types);
        assertEquals(2, sources.ids().size());
        assertEquals(0, calls.get());
        assertEquals(4, engine.prototypes(new ResourceLocation(id)).size());
        assertSame(sources.get(id), sources.get(id));
        assertEquals(1, calls.get());
    }
}
