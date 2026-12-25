package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.resource.ResourceJeiRenderer;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.client.gui.UiRect;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.recipe.condition.*;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import org.junit.BeforeClass;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class FlowRecipeLayoutTest {
    @BeforeClass public static void init() { Bootstrap.register(); }

    private static void check(FlowRecipeLayout layout, int inputs, int outputs) {
        Set<Integer> left = new HashSet<>(), right = new HashSet<>();
        for (int p = 0; p < layout.pages; p++) {
            List<UiRect> seen = new ArrayList<>(Arrays.asList(layout.header, layout.conditions, layout.arrow,
                    layout.previous, layout.next, layout.number, layout.preview, layout.project));
            for (FlowRecipeLayout.Cell cell : layout.page(p)) {
                assertTrue((cell.input ? left : right).add(cell.index));
                assertTrue(cell.index >= 0 && cell.index < (cell.input ? inputs : outputs));
                assertTrue(cell.input ? cell.bounds.right() <= layout.arrow.x : cell.bounds.x >= layout.arrow.right());
                seen.add(cell.bounds);
            }
            for (int i = 0; i < seen.size(); i++) {
                assertTrue(layout.canvas.contains(seen.get(i)));
                for (int j = 0; j < i; j++) assertFalse(seen.get(j).overlaps(seen.get(i)));
            }
        }
        assertEquals(inputs, left.size());
        assertEquals(outputs, right.size());
    }

    @Test public void smallMediumAndAsymmetricPagesFit() {
        check(new FlowRecipeLayout(2, 1), 2, 1);
        check(new FlowRecipeLayout(9, 6), 9, 6);
        check(new FlowRecipeLayout(215, 176, 60, 2), 60, 2);
        check(new FlowRecipeLayout(138, 74, 0, 11), 0, 11);
        assertThrows(IllegalArgumentException.class, () -> new FlowRecipeLayout(100, 50, 2, 1));
    }

    @SuppressWarnings("unchecked")
    @Test public void endgameMixedRecipeRendersEveryRequirementExactlyOnce() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        AtomicInteger customCalls = new AtomicInteger();
        ResourceType<String, String, Object> custom = (ResourceType<String, String, Object>) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{ResourceType.class}, (proxy, method, args) -> {
                    if (method.getName().equals("id")) return new ResourceLocation("pack", "mana");
                    if (method.getName().equals("jeiRenderer")) return (ResourceJeiRenderer<String>) (s, x, y, c) -> {
                        customCalls.incrementAndGet();
                        c.drawText(s, x, y, 42);
                    };
                    throw new AssertionError(method);
                });
        types.register(custom);
        CompiledRecipe.Builder builder = new CompiledRecipe.Builder(new ResourceLocation("mmceu", "forge"),
                new ResourceLocation("mmceu", "all")).parallel(64).modes(5).duration(120)
                .when(new DimensionCondition(-1)).when(new BiomeCondition(new ResourceLocation("minecraft", "plains")))
                .when(new TimeOfDayCondition(1000, 6000)).when(new AltitudeCondition(32, 128))
                .when(new WeatherCondition(WeatherCondition.Weather.RAIN)).when(new CustomDataCondition("tier", "A"));
        Set<RecipeRequirement<?, ?, ?>> expected = new HashSet<>();
        for (int i = 0; i < 52; i++) {
            HatchRole io = i < 28 ? HatchRole.INPUT : HatchRole.OUTPUT;
            RecipeRequirement<?, ?, ?> line;
            switch (i % 4) {
                case 0: line = new RecipeRequirement<>(BuiltinResources.ITEM, io,
                        new ItemRequirementStack(Items.IRON_INGOT, 0, i + 1), false, i == 0 ? 0 : .25f, "", true, false); break;
                case 1: line = new RecipeRequirement<>(BuiltinResources.FLUID, io,
                        new FluidRequirementStack(FluidRegistry.WATER, i + 1), false, 1, "tank" + i, true, false); break;
                case 2: line = new RecipeRequirement<>(BuiltinResources.ENERGY, io,
                        new EnergyRequirementStack(i + 1, true), true, 1, "", true, false); break;
                default: line = new RecipeRequirement<>(custom, io, "mana" + i);
            }
            expected.add(line);
            builder.add(line);
        }
        FlowRecipeModel model = new FlowRecipeModel(builder.build(types::ordinalOf));
        check(model.layout, 28, 24);
        assertEquals(4, model.layout.pages);
        assertTrue(model.header.contains("64") && model.header.contains("0x5"));
        assertEquals(Arrays.asList("dimension -1", "biome minecraft:plains", "time_of_day 1000..6000",
                "altitude 32..128", "weather RAIN", "custom_data tier=A"), model.conditions);
        ResourceTypeJeiBridge bridge = new ResourceTypeJeiBridge();
        AtomicInteger calls = new AtomicInteger();
        Set<String> badges = new HashSet<>();
        List<Integer> counts = new ArrayList<>();
        do {
            counts.add(model.cells().size());
            for (FlowRecipeLayout.Cell cell : model.cells()) {
                RecipeRequirement<?, ?, ?> line = model.line(cell);
                assertTrue(expected.remove(line));
                badges.add(ResourceTypeJeiBridge.badge(line));
                bridge.render(line, cell.bounds.x, cell.bounds.y, (s, x, y, color) -> {
                    assertTrue(cell.bounds.contains(x, y));
                    calls.incrementAndGet();
                });
            }
        } while (model.click(model.layout.next.x, model.layout.next.y, () -> fail(), () -> fail()));
        assertTrue(expected.isEmpty());
        assertEquals(52, calls.get());
        assertEquals(13, customCalls.get());
        assertTrue(badges.containsAll(Arrays.asList("0%", "25%", "/t")));
        assertEquals(Arrays.asList(18, 18, 15, 1), counts);
        AtomicInteger actions = new AtomicInteger();
        model.click(model.layout.preview.x, model.layout.preview.y, actions::incrementAndGet, () -> fail());
        model.click(model.layout.project.x, model.layout.project.y, () -> fail(), actions::incrementAndGet);
        assertEquals(2, actions.get());
        System.out.println("28 inputs + 24 outputs, page counts " + counts + ", 52 unique, 13 custom renderer calls");
    }

    @Test public void meInputRecipeTransferMergesDuplicatesAndPreservesExistingFilters() {
        ItemStack[] existing = new ItemStack[16];
        int[] targets = new int[16];
        existing[0] = new ItemStack(Items.IRON_INGOT, 1);
        targets[0] = 4;
        existing[1] = new ItemStack(Items.GOLD_INGOT, 1);
        targets[1] = 8;

        List<MEInputRecipeTransferHandler.SlotAssignment> updates = MEInputRecipeTransferHandler.planTransfers(
                existing, targets, Arrays.asList(
                        new ItemStack(Items.IRON_INGOT, 6),
                        new ItemStack(Items.IRON_INGOT, 2),
                        new ItemStack(Items.DIAMOND, 3)));
        assertEquals(2, updates.size());
        assertEquals(0, updates.get(0).slot);
        assertEquals(Items.IRON_INGOT, updates.get(0).template.getItem());
        assertEquals(8, updates.get(0).target);
        assertEquals(2, updates.get(1).slot);
        assertEquals(Items.DIAMOND, updates.get(1).template.getItem());
        assertEquals(3, updates.get(1).target);

        // Apply updates and re-transferring a smaller subset produces zero redundant changes.
        existing[0] = updates.get(0).template;
        targets[0] = updates.get(0).target;
        existing[2] = updates.get(1).template;
        targets[2] = updates.get(1).target;
        assertTrue(MEInputRecipeTransferHandler.planTransfers(existing, targets,
                Arrays.asList(new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.GOLD_INGOT, 5))).isEmpty());
    }
}
