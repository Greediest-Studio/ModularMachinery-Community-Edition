package com.shiver.mmceu.client.jei;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeCondition;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.api.resource.ResourceJeiRenderer;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.client.gui.container.UiRect;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.*;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import mezz.jei.api.ingredients.IIngredients;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import org.junit.BeforeClass;
import org.junit.Test;

public class FlowRecipeLayoutTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static void check(FlowRecipeLayout layout, int inputs, int outputs) {
        Set<Integer> left = new HashSet<>(), right = new HashSet<>();
        for (int p = 0; p < layout.pages; p++) {
            List<UiRect> seen = new ArrayList<>(Arrays.asList(
                    layout.header,
                    layout.conditions,
                    layout.arrow,
                    layout.previous,
                    layout.next,
                    layout.number,
                    layout.preview,
                    layout.project));
            if (layout.energyIn != null) {
                seen.add(layout.energyIn);
            }
            if (layout.energyOut != null) {
                seen.add(layout.energyOut);
            }
            for (FlowRecipeLayout.Cell cell : layout.page(p)) {
                assertTrue((cell.input ? left : right).add(cell.index));
                assertTrue(cell.index >= 0 && cell.index < (cell.input ? inputs : outputs));
                assertTrue(cell.input ? cell.bounds.right() <= layout.arrow.x : cell.bounds.x >= layout.arrow.right());
                seen.add(cell.bounds);
            }
            for (int i = 0; i < seen.size(); i++) {
                assertTrue(layout.canvas.contains(seen.get(i)));
                for (int j = 0; j < i; j++) {
                    assertFalse(seen.get(j).overlaps(seen.get(i)));
                }
            }
        }
        assertEquals(inputs, left.size());
        assertEquals(outputs, right.size());
    }

    @Test
    public void smallMediumAndAsymmetricPagesFit() {
        check(new FlowRecipeLayout(2, 1), 2, 1);
        check(new FlowRecipeLayout(9, 6), 9, 6);
        for (int i = 0; i <= 24; i++) {
            FlowRecipeLayout layout = new FlowRecipeLayout(i, 24 - i);
            check(layout, i, 24 - i);
            assertEquals(1, layout.pages);
        }
        check(new FlowRecipeLayout(215, 176, 60, 2), 60, 2);
        check(new FlowRecipeLayout(138, 74, 0, 11), 0, 11);
        assertThrows(IllegalArgumentException.class, () -> new FlowRecipeLayout(100, 50, 2, 1));
    }

    private static RecipeCondition cond(String key, String params) {
        return new RecipeCondition() {
            @Override
            public boolean test(ConditionContext context) {
                return true;
            }

            @Override
            public String failureKey() {
                return "mmceu.condition." + key;
            }

            @Override
            public String parameters() {
                return params;
            }
        };
    }

    @SuppressWarnings("unchecked")
    @Test
    public void endgameMixedRecipeRendersEveryRequirementExactlyOnce() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        AtomicInteger customCalls = new AtomicInteger();
        ResourceType<String, String, Object> custom = (ResourceType<String, String, Object>) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {ResourceType.class}, (proxy, method, args) -> {
                    if (method.getName().equals("id")) {
                        return new ResourceLocation("pack", "mana");
                    }
                    if (method.getName().equals("jeiRenderer")) {
                        return (ResourceJeiRenderer<String>) (s, x, y, c) -> {
                            customCalls.incrementAndGet();
                            c.drawText(s, x, y, 42);
                        };
                    }
                    throw new AssertionError(method);
                });
        types.register(custom);
        CompiledRecipe.Builder builder = new CompiledRecipe.Builder(
                        new ResourceLocation("mmceu", "forge"), new ResourceLocation("mmceu", "all"))
                .parallel(64)
                .modes(5)
                .duration(120)
                .when(cond("dimension", "-1"))
                .when(cond("biome", "minecraft:plains"))
                .when(cond("time_of_day", "1000..6000"))
                .when(cond("altitude", "32..128"))
                .when(cond("weather", "RAIN"))
                .when(cond("custom_data", "tier=A"));
        Set<RecipeRequirement<?, ?, ?>> expected = new HashSet<>();
        for (int i = 0; i < 52; i++) {
            HatchRole io = i < 28 ? HatchRole.INPUT : HatchRole.OUTPUT;
            RecipeRequirement<?, ?, ?> line;
            switch (i % 4) {
                case 0:
                    line = new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            io,
                            new ItemRequirementStack(Items.IRON_INGOT, 0, i + 1),
                            false,
                            i == 0 ? 0 : .25f,
                            "",
                            true,
                            false);
                    break;
                case 1:
                    line = new RecipeRequirement<>(
                            BuiltinResources.FLUID,
                            io,
                            new FluidRequirementStack(FluidRegistry.WATER, i + 1),
                            false,
                            1,
                            "tank" + i,
                            true,
                            false);
                    break;
                case 2:
                    line = new RecipeRequirement<>(
                            BuiltinResources.ENERGY,
                            io,
                            new EnergyRequirementStack(i + 1, true),
                            true,
                            1,
                            "",
                            true,
                            false);
                    break;
                default:
                    line = new RecipeRequirement<>(custom, io, "mana" + i);
            }
            expected.add(line);
            builder.add(line);
        }
        FlowRecipeModel model = new FlowRecipeModel(builder.build(types::ordinalOf));
        check(model.layout, 21, 18);
        assertEquals(2, model.layout.pages);
        assertEquals(105, model.inputEnergy.perTick().intValueExact());
        assertEquals(246 * 120, model.outputEnergy.total(120).intValueExact());
        expected.removeIf(line -> line.stack instanceof EnergyRequirementStack);
        assertEquals(39, expected.size());
        assertFalse(model.formatHeader(FlowRecipeLayoutTest::label).contains("0x"));
        Map<String, Integer> indexed = new HashMap<>();
        IIngredients recorder = (IIngredients) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IIngredients.class}, (p, method, args) -> {
                    indexed.put(method.getName(), ((List<?>) args[1]).size());
                    return null;
                });
        new FlowRecipeWrapper(model.recipe).getIngredients(recorder);
        assertEquals(Integer.valueOf(7), indexed.get("setInputLists"));
        assertEquals(Integer.valueOf(6), indexed.get("setOutputLists"));
        assertEquals(Integer.valueOf(7), indexed.get("setInputs"));
        assertEquals(Integer.valueOf(6), indexed.get("setOutputs"));
        assertEquals(
                Arrays.asList(
                        "dimension -1",
                        "biome minecraft:plains",
                        "time_of_day 1000..6000",
                        "altitude 32..128",
                        "weather RAIN",
                        "custom_data tier=A"),
                model.conditions);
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
        assertEquals(39, calls.get());
        assertEquals(13, customCalls.get());
        assertTrue(badges.containsAll(Arrays.asList("0%", "25%")));
        assertEquals(Arrays.asList(30, 9), counts);
        AtomicInteger actions = new AtomicInteger();
        model.click(model.layout.preview.x, model.layout.preview.y, actions::incrementAndGet, () -> fail());
        model.click(model.layout.project.x, model.layout.project.y, () -> fail(), actions::incrementAndGet);
        assertEquals(2, actions.get());
    }

    @Test
    public void meInputRecipeTransferMergesDuplicatesAndPreservesExistingFilters() {
        ItemStack[] existing = new ItemStack[16];
        int[] targets = new int[16];
        existing[0] = new ItemStack(Items.IRON_INGOT, 1);
        targets[0] = 4;
        existing[1] = new ItemStack(Items.GOLD_INGOT, 1);
        targets[1] = 8;

        List<MEInputRecipeTransferHandler.SlotAssignment> updates = MEInputRecipeTransferHandler.planTransfers(
                existing,
                targets,
                Arrays.asList(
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

        existing[0] = updates.get(0).template;
        targets[0] = updates.get(0).target;
        existing[2] = updates.get(1).template;
        targets[2] = updates.get(1).target;
        assertTrue(MEInputRecipeTransferHandler.planTransfers(
                        existing,
                        targets,
                        Arrays.asList(new ItemStack(Items.IRON_INGOT, 2), new ItemStack(Items.GOLD_INGOT, 5)))
                .isEmpty());
    }

    private static String label(String key, Object[] args) {
        return key.replace("lang.", "translated.") + Arrays.toString(args);
    }

    @Test
    public void advancedPreviewsKeepIndependentCostsAndRealTags() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        ResourceLocation id = new ResourceLocation("mmceu:example");
        FlowRecipeWrapper wrapper = new FlowRecipeWrapper(new CompiledRecipe.Builder(id, id).build(types::ordinalOf));
        NBTTagCompound preview = new NBTTagCompound();
        preview.setString("view", "only");
        ItemSpec.Modifier mod = new ItemSpec.Modifier(new ResourceLocation("mmceu:duration"), true, .5, true, false);
        ItemSpec.Catalyst cat =
                new ItemSpec.Catalyst(true, Collections.singletonList(mod), Collections.singletonList("lang.bonus"));
        ItemRequirementStack a = new ItemRequirementStack(Items.COAL, 0, 1)
                .withSpec(new ItemSpec(preview, 2, 6, 3, .25f, null, Collections.emptyList(), cat, false, false));
        ItemRequirementStack b = new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, .75f, null, Collections.emptyList(), null, false, false));
        var line = new RecipeRequirement<>(BuiltinResources.ITEM, HatchRole.INPUT, a);
        assertEquals("2~6", ResourceTypeJeiBridge.displayAmount(line));
        assertTrue(ResourceTypeJeiBridge.badge(line).contains("×P"));
        ItemStack shown = wrapper.choices(a).get(0);
        assertEquals(6, shown.getCount());
        assertEquals("only", shown.getTagCompound().getString("view"));
        assertNull(a.tag());
        String hover = wrapper.tooltip(line, FlowRecipeLayoutTest::label).toString();
        assertTrue(hover.contains(shown.getDisplayName()) && hover.contains("only") && hover.contains("×6"));
        String tips =
                FlowRecipeWrapper.options(line, FlowRecipeLayoutTest::label).toString();
        for (String key : Arrays.asList("wear[3]", "catalyst", "each", "translated.bonus", "duration", "×0.5")) {
            assertTrue(tips, tips.contains(key));
        }
        for (boolean random : new boolean[] {false, true}) {
            ItemRequirementStack pool = new ItemRequirementStack(Arrays.asList(a, b), 6)
                    .withSpec(new ItemSpec(null, 1, 6, 0, 1, null, Collections.emptyList(), null, true, random));
            assertEquals(1, wrapper.choices(pool).get(1).getCount());
            var row = new RecipeRequirement<>(BuiltinResources.ITEM, random ? HatchRole.OUTPUT : HatchRole.INPUT, pool);
            tips = FlowRecipeWrapper.options(row, FlowRecipeLayoutTest::label).toString();
            assertTrue(tips.contains("2~6") && tips.contains(random ? "pool" : "alternatives"));
            assertTrue(tips.contains(random ? "weight[0.75]" : "75%"));
        }
        ItemRequirementStack fuel = ItemRequirementStack.fuel(7200);
        assertTrue(wrapper.choices(fuel).size() >= 4);
        assertTrue(FlowRecipeWrapper.options(
                        new RecipeRequirement<>(BuiltinResources.ITEM, HatchRole.INPUT, fuel),
                        FlowRecipeLayoutTest::label)
                .toString()
                .contains("burn[7200]"));
    }

    @Test
    public void nativeGasIndexAndSlotsUseGasStacksInBothDirections() {
        var gas = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_jei_gas", 0x55aa88));
        var type = new com.shiver.mmceu.compat.mekanism.GasResourceType();
        var id = new ResourceLocation("mmceu:gas");
        var builder = new CompiledRecipe.Builder(id, id);
        for (var role : Arrays.asList(HatchRole.INPUT, HatchRole.OUTPUT)) {
            builder.add(new RecipeRequirement<>(
                    type,
                    role,
                    new com.shiver.mmceu.compat.mekanism.GasRequirementStack(gas, role == HatchRole.INPUT ? 50 : 120)));
        }
        var model = new FlowRecipeModel(builder.build(t -> 0));
        var adapter = NativeJeiResources.MekGasJeiBridge.adapter();
        List<Integer> amounts = new ArrayList<>();
        IIngredients out = (IIngredients) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IIngredients.class}, (p, method, args) -> {
                    assertSame(mekanism.client.jei.MekanismJEI.TYPE_GAS, args[0]);
                    var stack = (mekanism.api.gas.GasStack) ((List<?>) args[1]).get(0);
                    assertSame(gas, stack.getGas());
                    amounts.add(stack.amount);
                    return null;
                });
        adapter.add(out, model.inputs, true);
        adapter.add(out, model.outputs, false);
        assertEquals(Arrays.asList(50, 120), amounts);
        List<Boolean> roles = new ArrayList<>();
        var group = Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {mezz.jei.api.gui.IGuiIngredientGroup.class},
                (p, method, args) -> {
                    if (method.getName().equals("init")) {
                        roles.add((Boolean) args[1]);
                    }
                    if (method.getName().equals("set")) {
                        assertTrue(args[1] instanceof mekanism.api.gas.GasStack);
                    }
                    return null;
                });
        var layout = (mezz.jei.api.gui.IRecipeLayout) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {mezz.jei.api.gui.IRecipeLayout.class},
                (p, method, args) -> {
                    assertSame(mekanism.client.jei.MekanismJEI.TYPE_GAS, args[0]);
                    return group;
                });
        Set<Object> bound = new HashSet<>();
        adapter.slots(layout, model, bound);
        assertEquals(Arrays.asList(true, false), roles);
        assertEquals(2, bound.size());
    }

    @Test
    public void machineLabelsAndDedicatedCatalystsStayMachineSpecific() {
        ResourceLocation id = new ResourceLocation("mmceu:forge");
        MachineMeta meta = new MachineMeta(
                id,
                "",
                "Forge",
                0,
                Arrays.asList("lang.speed=1", "lang.speed=2"),
                2,
                Collections.emptyList(),
                Collections.emptyList(),
                Collections.singletonMap("lang.speed=2", "lang.fast"));
        for (boolean grouped : new boolean[] {true, false}) {
            CompiledRecipe r = new CompiledRecipe.Builder(id, id)
                    .modes(2)
                    .duration(100)
                    .controls(
                            grouped ? Collections.singletonMap("lang.speed", 2) : Collections.emptyMap(),
                            Collections.singletonList(new SmartInterfaceRequirement("heat", 2, 6)))
                    .threadName("core")
                    .maxThreads(3)
                    .parallelism(false, 1, 0, 1)
                    .tooltips(Collections.singletonList("lang.note"))
                    .build(t -> 0);
            FlowRecipeModel model = new FlowRecipeModel(r, meta);
            String header = model.formatHeader(FlowRecipeLayoutTest::label);
            assertTrue(header.contains("translated.fast") && header.contains("translated.speed"));
            String details = model.details(FlowRecipeLayoutTest::label).toString();
            for (String part : Arrays.asList(
                    "jei.mmceu.recipe.time[5.0, 100]",
                    "translated.note",
                    "heat",
                    "2.0, 6.0",
                    "core",
                    "threads[3]",
                    "serial")) {
                assertTrue(details, details.contains(part));
            }
        }
        var categories = Arrays.asList(
                category(id, ""), category(id, "smelting"), category(new ResourceLocation("mmceu:other"), ""));
        var controllers = com.shiver.mmceu.core.block.ModContent.buildDedicatedControllers(id, "Forge", 0, true, false);
        assertEquals(2, controllers.size());
        for (var block : controllers) {
            assertArrayEquals(
                    new String[] {
                        StructurePreviewCategory.uidFor(id),
                        FlowRecipeCategory.uidFor(id, ""),
                        FlowRecipeCategory.uidFor(id, "smelting")
                    },
                    FlowJeiPlugin.catalystCategories(block.boundMachineId(), categories));
        }
        assertEquals(StructurePreviewCategory.UID, FlowJeiPlugin.resolvePreviewCategoryUid(id, Collections.emptySet()));
        assertEquals(
                StructurePreviewCategory.uidFor(id),
                FlowJeiPlugin.resolvePreviewCategoryUid(
                        id, Collections.singleton(StructurePreviewCategory.uidFor(id))));
        var otherControllers = com.shiver.mmceu.core.block.ModContent.buildDedicatedControllers(
                new ResourceLocation("mmceu:other"), "Other", 0, false, false);
        var allControllers = new ArrayList<com.shiver.mmceu.machine.BlockController>();
        allControllers.addAll(controllers);
        allControllers.addAll(otherControllers);
        var outputs = StructurePreviewWrapper.outputStacks(
                meta,
                allControllers,
                block -> new ItemStack(
                        block.isFactory() ? net.minecraft.init.Items.GOLD_INGOT : net.minecraft.init.Items.IRON_INGOT));
        assertEquals(2, outputs.size());
        assertSame(net.minecraft.init.Items.IRON_INGOT, outputs.get(0).getItem());
        assertSame(net.minecraft.init.Items.GOLD_INGOT, outputs.get(1).getItem());
        MachineMeta ordinary = new MachineMeta(id, "", "Forge", 0, Collections.emptyList(), 1);
        assertEquals(
                1,
                StructurePreviewWrapper.outputStacks(
                                ordinary, allControllers, block -> new ItemStack(net.minecraft.init.Items.IRON_INGOT))
                        .size());
    }

    private FlowRecipeCategory category(ResourceLocation id, String sub) {
        var blank = new mezz.jei.api.gui.IDrawable() {
            public int getWidth() {
                return 170;
            }

            public int getHeight() {
                return 166;
            }

            public void draw(net.minecraft.client.Minecraft mc, int x, int y) {}
        };
        return new FlowRecipeCategory(
                FlowRecipeCategory.uidFor(id, sub), "", blank, null, null, id, sub, ItemStack.EMPTY);
    }

    @Test
    public void structurePreviewCategoryUsesDedicatedTabIcon() throws Exception {
        assertEquals(
                new ResourceLocation("mmceu", "textures/gui/jei_structure_preview_icon.png"),
                StructurePreviewCategory.TAB_ICON);
        try (java.io.InputStream in = StructurePreviewCategory.class.getResourceAsStream(
                "/assets/mmceu/textures/gui/jei_structure_preview_icon.png")) {
            assertNotNull(in);
            java.awt.image.BufferedImage image = javax.imageio.ImageIO.read(in);
            assertNotNull(image);
            assertEquals(16, image.getWidth());
            assertEquals(16, image.getHeight());
            assertEquals(0, (image.getRGB(0, 0) >>> 24));
            assertEquals(0xFF38B6FF, image.getRGB(7, 4));
            assertEquals(0xFFEBEFF4, image.getRGB(7, 8));
            assertEquals(0xFF616873, image.getRGB(7, 12));
        }
        mezz.jei.api.gui.IDrawableStatic built = new mezz.jei.api.gui.IDrawableStatic() {
            @Override
            public int getWidth() {
                return 16;
            }

            @Override
            public int getHeight() {
                return 16;
            }

            @Override
            public void draw(net.minecraft.client.Minecraft mc, int xOffset, int yOffset) {}

            @Override
            public void draw(
                    net.minecraft.client.Minecraft mc,
                    int xOffset,
                    int yOffset,
                    int maskTop,
                    int maskBottom,
                    int maskLeft,
                    int maskRight) {}
        };
        List<String> calls = new ArrayList<>();
        mezz.jei.api.gui.IDrawableBuilder builder = new mezz.jei.api.gui.IDrawableBuilder() {
            @Override
            public mezz.jei.api.gui.IDrawableBuilder setTextureSize(int width, int height) {
                calls.add("size:" + width + "x" + height);
                return this;
            }

            @Override
            public mezz.jei.api.gui.IDrawableBuilder addPadding(
                    int paddingTop, int paddingBottom, int paddingLeft, int paddingRight) {
                return this;
            }

            @Override
            public mezz.jei.api.gui.IDrawableBuilder trim(int trimTop, int trimBottom, int trimLeft, int trimRight) {
                return this;
            }

            @Override
            public mezz.jei.api.gui.IDrawableStatic build() {
                calls.add("build");
                return built;
            }

            @Override
            public mezz.jei.api.gui.IDrawableAnimated buildAnimated(
                    int ticksPerCycle,
                    mezz.jei.api.gui.IDrawableAnimated.StartDirection startDirection,
                    boolean inverted) {
                throw new UnsupportedOperationException();
            }

            @Override
            public mezz.jei.api.gui.IDrawableAnimated buildAnimated(
                    mezz.jei.api.gui.ITickTimer tickTimer,
                    mezz.jei.api.gui.IDrawableAnimated.StartDirection startDirection) {
                throw new UnsupportedOperationException();
            }
        };
        mezz.jei.api.IGuiHelper gui = new mezz.jei.api.IGuiHelper() {
            @Override
            public mezz.jei.api.gui.IDrawableBuilder drawableBuilder(
                    ResourceLocation resourceLocation, int u, int v, int width, int height) {
                assertEquals(StructurePreviewCategory.TAB_ICON, resourceLocation);
                assertEquals(0, u);
                assertEquals(0, v);
                assertEquals(16, width);
                assertEquals(16, height);
                calls.add("drawableBuilder");
                return builder;
            }

            @Override
            public mezz.jei.api.gui.IDrawableAnimated createAnimatedDrawable(
                    mezz.jei.api.gui.IDrawableStatic drawable,
                    int ticksPerCycle,
                    mezz.jei.api.gui.IDrawableAnimated.StartDirection startDirection,
                    boolean inverted) {
                throw new UnsupportedOperationException();
            }

            @Override
            public mezz.jei.api.gui.IDrawableStatic getSlotDrawable() {
                throw new UnsupportedOperationException();
            }

            @Override
            public mezz.jei.api.gui.IDrawableStatic createBlankDrawable(int width, int height) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <V> mezz.jei.api.gui.IDrawable createDrawableIngredient(V ingredient) {
                throw new UnsupportedOperationException();
            }

            @Override
            public mezz.jei.api.gui.ICraftingGridHelper createCraftingGridHelper(
                    int craftInputSlot1, int craftOutputSlot) {
                throw new UnsupportedOperationException();
            }

            @Override
            public mezz.jei.api.gui.ITickTimer createTickTimer(int ticksPerCycle, int maxValue, boolean countDown) {
                throw new UnsupportedOperationException();
            }
        };
        mezz.jei.api.gui.IDrawable icon = FlowJeiPlugin.createPreviewTabIcon(gui);
        assertSame(built, icon);
        assertEquals(Arrays.asList("drawableBuilder", "size:16x16", "build"), calls);
        StructurePreviewCategory fallback = new StructurePreviewCategory(built, icon);
        assertSame(icon, fallback.getIcon());
        ResourceLocation machineId = new ResourceLocation("mmceu:forge");
        StructurePreviewCategory perMachine =
                new StructurePreviewCategory(StructurePreviewCategory.uidFor(machineId), "", built, icon, machineId);
        assertSame(icon, perMachine.getIcon());
    }
}
