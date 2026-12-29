package com.shiver.mmceu.client.jei;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ItemSpec;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.EnergyRequirementStack;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.awt.Point;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mezz.jei.api.ingredients.IIngredients;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class FlowRecipeLayoutTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void classicLayoutSortsEnergyFluidItemAndSizesDynamically() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        ResourceLocation id = new ResourceLocation("mmceu", "forge");

        CompiledRecipe small = new CompiledRecipe.Builder(id, new ResourceLocation("mmceu", "r1"))
                .duration(100)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                .build(types::ordinalOf);

        CompiledRecipe mixed = new CompiledRecipe.Builder(id, new ResourceLocation("mmceu", "r2"))
                .duration(200)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ENERGY,
                        HatchRole.INPUT,
                        new EnergyRequirementStack(128, true),
                        true,
                        1,
                        "",
                        true,
                        false))
                .add(new RecipeRequirement<>(
                        BuiltinResources.FLUID, HatchRole.INPUT, new FluidRequirementStack(FluidRegistry.WATER, 1000)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 2)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.COAL, 0, 1)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.DIAMOND, 0, 1)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.FLUID, HatchRole.OUTPUT, new FluidRequirementStack(FluidRegistry.LAVA, 500)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ENERGY,
                        HatchRole.OUTPUT,
                        new EnergyRequirementStack(64, true),
                        true,
                        1,
                        "",
                        true,
                        false))
                .build(types::ordinalOf);

        FlowRecipeCategory category = new FlowRecipeCategory(
                FlowRecipeCategory.uidFor(id, ""),
                "Forge",
                null,
                null,
                id,
                ItemStack.EMPTY,
                null,
                Arrays.asList(small, mixed));

        // Input side: Energy(x=4) -> Fluid(x=22) -> 2 Items(x=40, y=0 and y=18)
        assertEquals(4, category.inputSlots.size());
        assertSame(BuiltinJeiAdapters.ENERGY, category.inputSlots.get(0).adapter());
        assertEquals(
                new Point(4, 0),
                new Point(
                        category.inputSlots.get(0).x(),
                        category.inputSlots.get(0).y()));
        assertSame(BuiltinJeiAdapters.FLUID, category.inputSlots.get(1).adapter());
        assertEquals(
                new Point(22, 0),
                new Point(
                        category.inputSlots.get(1).x(),
                        category.inputSlots.get(1).y()));
        assertSame(BuiltinJeiAdapters.ITEM, category.inputSlots.get(2).adapter());
        assertEquals(
                new Point(40, 0),
                new Point(
                        category.inputSlots.get(2).x(),
                        category.inputSlots.get(2).y()));
        assertSame(BuiltinJeiAdapters.ITEM, category.inputSlots.get(3).adapter());
        assertEquals(
                new Point(40, 18),
                new Point(
                        category.inputSlots.get(3).x(),
                        category.inputSlots.get(3).y()));

        // Arrow after inputs + 4px gap: 40 + 18 + 4 = 62
        assertEquals(62, category.offsetProcessArrow.x);
        assertEquals(22, category.rectangleProcessArrow.width);
        assertEquals(15, category.rectangleProcessArrow.height);

        // Output side: Item(x=88) -> Fluid(x=106) -> Energy(x=124)
        assertEquals(3, category.outputSlots.size());
        assertSame(BuiltinJeiAdapters.ITEM, category.outputSlots.get(0).adapter());
        assertEquals(
                new Point(88, 0),
                new Point(
                        category.outputSlots.get(0).x(),
                        category.outputSlots.get(0).y()));
        assertSame(BuiltinJeiAdapters.FLUID, category.outputSlots.get(1).adapter());
        assertEquals(
                new Point(106, 0),
                new Point(
                        category.outputSlots.get(1).x(),
                        category.outputSlots.get(1).y()));
        assertSame(BuiltinJeiAdapters.ENERGY, category.outputSlots.get(2).adapter());
        assertEquals(
                new Point(124, 0),
                new Point(
                        category.outputSlots.get(2).x(),
                        category.outputSlots.get(2).y()));

        // Energy bar height (63) + Energy In/Out tooltip height
        assertTrue(category.realHeight > 63);
        assertTrue(category.realWidth >= 142);

        // Arrow hover shows duration tooltip; outside arrow shows none
        FlowRecipeWrapper wrapper = new FlowRecipeWrapper(category, mixed, null);
        assertEquals(
                1,
                wrapper.getTooltipStrings(category.rectangleProcessArrow.x + 1, category.rectangleProcessArrow.y + 1)
                        .size());
        assertTrue(wrapper.getTooltipStrings(0, 0).isEmpty());
    }

    @Test
    public void classicItemAndFluidGridCountsMatch7f046221() {
        assertEquals(1, BuiltinJeiAdapters.ITEM_LAYOUT.maxColumns(1));
        assertEquals(1, BuiltinJeiAdapters.ITEM_LAYOUT.maxColumns(3));
        assertEquals(2, BuiltinJeiAdapters.ITEM_LAYOUT.maxColumns(4));
        assertEquals(3, BuiltinJeiAdapters.ITEM_LAYOUT.maxColumns(5));
        assertEquals(3, BuiltinJeiAdapters.ITEM_LAYOUT.maxColumns(9));
        assertEquals(4, BuiltinJeiAdapters.ITEM_LAYOUT.maxColumns(12));

        assertEquals(1, BuiltinJeiAdapters.TANK_LAYOUT.maxColumns(1));
        assertEquals(1, BuiltinJeiAdapters.TANK_LAYOUT.maxColumns(4));
        assertEquals(2, BuiltinJeiAdapters.TANK_LAYOUT.maxColumns(5));
        assertEquals(2, BuiltinJeiAdapters.TANK_LAYOUT.maxColumns(8));
    }

    @Test
    public void requirementTipsAndNumberFormattingMatch7f046221() {
        assertEquals("999", JeiNumberFormat.formatNumber(999L));
        assertEquals("1.5K", JeiNumberFormat.formatNumber(1500L));
        assertEquals("2.5M", JeiNumberFormat.formatNumber(2_500_000L));
        assertEquals("1K", JeiNumberFormat.formatNumberToInt(1500L));
        assertEquals("2M", JeiNumberFormat.formatNumberToInt(2_500_000L));

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        ResourceLocation id = new ResourceLocation("mmceu", "smelter");

        Map<String, MachineBehaviorSpec.SmartInfo> smartInfo = new HashMap<>();
        smartInfo.put("heat", new MachineBehaviorSpec.SmartInfo("", "", "", 0F, 0, "Heat: %.0f - %.0f K", 2));
        smartInfo.put("mode", new MachineBehaviorSpec.SmartInfo("", "", "", 0F, 0, "Mode: %.0f", 1));
        MachineDefinition def = new MachineDefinition(
                new MachineMeta(id, "", "Smelter", 0, Collections.emptyList(), 1),
                StructureBlueprint.builder()
                        .place(
                                1,
                                0,
                                0,
                                com.shiver.mmceu.api.structure.BlockMatcher.wildcard(net.minecraft.init.Blocks.STONE))
                        .build(),
                new MachineBehaviorSpec(
                        true,
                        1,
                        1,
                        MachineBehaviorSpec.FailurePolicy.RESET,
                        Arrays.asList("heat", "mode"),
                        false,
                        false,
                        Collections.emptyMap(),
                        smartInfo),
                new MachineVisualSpec(null, false, null, 0));

        CompiledRecipe recipe = new CompiledRecipe.Builder(id, new ResourceLocation("mmceu", "r"))
                .duration(100)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ENERGY,
                        HatchRole.INPUT,
                        new EnergyRequirementStack(1000, true),
                        true,
                        1,
                        "",
                        true,
                        false))
                .add(new RecipeRequirement<>(BuiltinResources.ITEM, HatchRole.INPUT, ItemRequirementStack.fuel(7200)))
                .controls(
                        Collections.emptyMap(),
                        Arrays.asList(
                                new SmartInterfaceRequirement("heat", 100F, 500F),
                                new SmartInterfaceRequirement("mode", 3F, 3F)))
                .tooltips(Collections.singletonList("custom.tip"))
                .build(types::ordinalOf);

        List<List<String>> groups = RecipeRequirementTips.buildRequirementTipGroups(recipe, def);
        assertEquals(3, groups.size());
        assertEquals(2, groups.get(0).size()); // Energy in (tick + total)
        assertEquals(2, groups.get(1).size()); // Fuel in (header + total)
        assertEquals(Arrays.asList("Heat: 100 - 500 K", "Mode: 3"), groups.get(2));
        assertEquals(Collections.singletonList("custom.tip"), RecipeRequirementTips.formatRecipeTooltips(recipe));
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

    @Test
    @SuppressWarnings("unchecked")
    public void itemCatalystArrayFluidAndGasEntriesProduceClassicOverlaysAndTooltips() {
        NBTTagCompound preview = new NBTTagCompound();
        preview.setString("view", "only");
        ItemSpec.Catalyst cat =
                new ItemSpec.Catalyst(true, Collections.emptyList(), Collections.singletonList("bonus.tip"));
        ItemRequirementStack a = new ItemRequirementStack(Items.COAL, 0, 1)
                .withSpec(new ItemSpec(preview, 2, 6, 0, .25f, null, Collections.emptyList(), cat, false, false));
        ItemRequirementStack b = new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)
                .withSpec(new ItemSpec(null, 1, 1, 0, .75f, null, Collections.emptyList(), null, false, false));

        RecipeRequirement<?, ?, ?> catReq =
                new RecipeRequirement<>(BuiltinResources.ITEM, HatchRole.INPUT, a, false, 0.25f, "", true, false);
        RecipeJeiEntry<ItemStack> catEntry = (RecipeJeiEntry<ItemStack>) RecipeJeiEntry.from(catReq);
        assertNotNull(catEntry);
        assertEquals(1, catEntry.itemOverlays().size());
        IngredientItemStack overlay = catEntry.itemOverlays().get(0);
        assertEquals(2, overlay.min());
        assertEquals(6, overlay.max());
        assertEquals(6, overlay.stack().getCount());
        assertEquals("only", overlay.stack().getTagCompound().getString("view"));
        assertNull(a.tag());

        List<String> catTips = new ArrayList<>();
        catEntry.onJEIHoverTooltip(0, true, overlay.stack(), catTips);
        assertTrue(catTips.contains("tooltip.machinery.chance.in"));
        assertTrue(catTips.contains("tooltip.machinery.min_max_amount.input"));
        assertTrue(catTips.contains("tooltip.machinery.catalyst"));
        assertTrue(catTips.contains("tooltip.machinery.catalyst.effect"));
        assertTrue(catTips.contains("bonus.tip"));

        ItemRequirementStack pool = new ItemRequirementStack(Arrays.asList(a, b), 6)
                .withSpec(new ItemSpec(null, 1, 6, 0, 1, null, Collections.emptyList(), null, true, true));
        RecipeRequirement<?, ?, ?> poolReq = new RecipeRequirement<>(BuiltinResources.ITEM, HatchRole.OUTPUT, pool);
        RecipeJeiEntry<ItemStack> poolEntry = (RecipeJeiEntry<ItemStack>) RecipeJeiEntry.from(poolReq);
        assertNotNull(poolEntry);
        assertEquals(2, poolEntry.itemOverlays().size());
        List<String> poolTips = new ArrayList<>();
        poolEntry.onJEIHoverTooltip(0, false, poolEntry.getJEIIORequirements().get(0), poolTips);
        assertTrue(poolTips.contains("tooltip.machinery.ingredient_array_output"));
        assertTrue(poolTips.stream().anyMatch(s -> s.contains("2 ~ 6")));

        RecipeRequirement<?, ?, ?> fluidPerTick = new RecipeRequirement<>(
                BuiltinResources.FLUID,
                HatchRole.INPUT,
                new FluidRequirementStack(FluidRegistry.WATER, 250),
                true,
                1,
                "",
                true,
                false);
        RecipeJeiEntry<FluidStack> fluidEntry = (RecipeJeiEntry<FluidStack>) RecipeJeiEntry.from(fluidPerTick);
        assertNotNull(fluidEntry);
        List<String> fluidTips = new ArrayList<>();
        fluidEntry.onJEIHoverTooltip(0, true, fluidEntry.getJEIIORequirements().get(0), fluidTips);
        assertEquals(Collections.singletonList("tooltip.fluid_pertick.in"), fluidTips);

        var gas = mekanism.api.gas.GasRegistry.register(new mekanism.api.gas.Gas("mmceu_jei_gas", 0x55aa88));
        var gasType = new com.shiver.mmceu.compat.mekanism.GasResourceType();
        RecipeRequirement<?, ?, ?> gasReq = new RecipeRequirement<>(
                gasType,
                HatchRole.OUTPUT,
                new com.shiver.mmceu.compat.mekanism.GasRequirementStack(gas, 120),
                true,
                1,
                "",
                true,
                false);
        RecipeJeiEntry<mekanism.api.gas.GasStack> gasEntry =
                com.shiver.mmceu.client.jei.compat.MekanismJeiModule.GAS_ADAPTER.createEntry(gasReq);
        assertNotNull(gasEntry);
        assertSame(gas, gasEntry.getJEIIORequirements().get(0).getGas());
        assertEquals(120, gasEntry.getJEIIORequirements().get(0).amount);
        List<String> gasTips = new ArrayList<>();
        gasEntry.onJEIHoverTooltip(0, false, gasEntry.getJEIIORequirements().get(0), gasTips);
        assertEquals(Collections.singletonList("tooltip.fluid_pertick.out"), gasTips);
    }

    @Test
    public void getIngredientsIndexesItemAndFluidLists() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        ResourceLocation id = new ResourceLocation("mmceu", "mixer");
        CompiledRecipe recipe = new CompiledRecipe.Builder(id, id)
                .duration(40)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 2)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.FLUID, HatchRole.INPUT, new FluidRequirementStack(FluidRegistry.WATER, 1000)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ENERGY,
                        HatchRole.INPUT,
                        new EnergyRequirementStack(100, true),
                        true,
                        1,
                        "",
                        true,
                        false))
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM, HatchRole.OUTPUT, new ItemRequirementStack(Items.GOLD_INGOT, 0, 1)))
                .build(types::ordinalOf);

        Map<String, Integer> calls = new HashMap<>();
        IIngredients recorder = (IIngredients) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IIngredients.class}, (p, method, args) -> {
                    calls.put(method.getName() + ":" + args[0], ((List<?>) args[1]).size());
                    return null;
                });
        new FlowRecipeWrapper(recipe).getIngredients(recorder);
        assertEquals(Integer.valueOf(1), calls.get("setInputLists:" + mezz.jei.api.ingredients.VanillaTypes.ITEM));
        assertEquals(Integer.valueOf(1), calls.get("setInputLists:" + mezz.jei.api.ingredients.VanillaTypes.FLUID));
        assertEquals(Integer.valueOf(1), calls.get("setOutputLists:" + mezz.jei.api.ingredients.VanillaTypes.ITEM));
        assertEquals(3, calls.size()); // Energy is excluded from IIngredients just like 7f046221
    }

    @Test
    public void machineCatalystsAndPreviewMappingStayMachineSpecific() {
        ResourceLocation id = new ResourceLocation("mmceu:forge");
        MachineMeta meta = new MachineMeta(id, "", "Forge", 0, Collections.emptyList(), 2);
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
                meta, allControllers, block -> new ItemStack(block.isFactory() ? Items.GOLD_INGOT : Items.IRON_INGOT));
        assertEquals(2, outputs.size());
        assertSame(Items.IRON_INGOT, outputs.get(0).getItem());
        assertSame(Items.GOLD_INGOT, outputs.get(1).getItem());
        MachineMeta ordinary = new MachineMeta(id, "", "Forge", 0, Collections.emptyList(), 1);
        assertEquals(
                1,
                StructurePreviewWrapper.outputStacks(ordinary, allControllers, block -> new ItemStack(Items.IRON_INGOT))
                        .size());
    }

    private FlowRecipeCategory category(ResourceLocation id, String sub) {
        return new FlowRecipeCategory(
                FlowRecipeCategory.uidFor(id, sub), "", null, null, id, ItemStack.EMPTY, null, Collections.emptyList());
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

    @Test
    public void customJeiResourceAdapterIntegratesWithLayoutIngredientsAndDynamicDraw() {
        ResourceLocation emberId = new ResourceLocation("mmceu", "test_ember");
        ResourceLocation meterId = new ResourceLocation("mmceu", "test_meter");
        com.shiver.mmceu.api.resource.ResourceType<String, String, Object> emberType = dummyResourceType(emberId);
        com.shiver.mmceu.api.resource.ResourceType<String, String, Object> meterType = dummyResourceType(meterId);

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        types.register(emberType);
        types.register(meterType);

        List<String> dynamicCalls = new ArrayList<>();
        JeiResourceAdapter<String> emberAdapter = new JeiResourceAdapter<String>() {
            private final SlotLayout layout = SlotLayout.simple(16, 2, 500);

            @Override
            public ResourceLocation resourceId() {
                return emberId;
            }

            @Override
            public Class<String> ingredientClass() {
                return String.class;
            }

            @Override
            public SlotLayout layout() {
                return layout;
            }

            @Override
            public RecipeJeiEntry<String> createEntry(RecipeRequirement<?, ?, ?> req) {
                return new RecipeJeiEntry<String>(req, this) {
                    @Override
                    public List<String> getJEIIORequirements() {
                        return Collections.singletonList("ember:" + req.stack);
                    }

                    @Override
                    public void onJEIHoverTooltip(
                            int slotIndex, boolean input, String ingredient, List<String> tooltip) {
                        tooltip.add((input ? "in:" : "out:") + ingredient);
                    }
                };
            }
        };

        JeiResourceAdapter<Void> meterAdapter = new JeiResourceAdapter<Void>() {
            private final SlotLayout layout = SlotLayout.of(10, 40, 0, 0, 1, 1200);

            @Override
            public ResourceLocation resourceId() {
                return meterId;
            }

            @Override
            public Class<Void> ingredientClass() {
                return null;
            }

            @Override
            public SlotLayout layout() {
                return layout;
            }

            @Override
            public RecipeJeiEntry<Void> createEntry(RecipeRequirement<?, ?, ?> req) {
                return RecipeJeiEntry.marker(req, this);
            }

            @Override
            public void drawDynamic(
                    net.minecraft.client.Minecraft mc, SlotLayout.Placed slot, CompiledRecipe recipe, HatchRole role) {
                dynamicCalls.add(role + "@" + slot.x() + "," + slot.y());
            }
        };

        JeiResourceRegistry.global().register(emberAdapter);
        JeiResourceRegistry.global().register(meterAdapter);
        try {
            ResourceLocation machineId = new ResourceLocation("mmceu", "custom_machine");
            CompiledRecipe recipe = new CompiledRecipe.Builder(machineId, new ResourceLocation("mmceu", "r_custom"))
                    .duration(60)
                    .add(new RecipeRequirement<>(meterType, HatchRole.INPUT, "50"))
                    .add(new RecipeRequirement<>(emberType, HatchRole.INPUT, "50"))
                    .add(new RecipeRequirement<>(emberType, HatchRole.INPUT, "75"))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM, HatchRole.INPUT, new ItemRequirementStack(Items.IRON_INGOT, 0, 1)))
                    .add(new RecipeRequirement<>(emberType, HatchRole.OUTPUT, "75"))
                    .add(new RecipeRequirement<>(meterType, HatchRole.OUTPUT, "50"))
                    .build(types::ordinalOf);

            FlowRecipeCategory category = new FlowRecipeCategory(
                    FlowRecipeCategory.uidFor(machineId, ""),
                    "Custom",
                    null,
                    null,
                    machineId,
                    ItemStack.EMPTY,
                    null,
                    Collections.singletonList(recipe));

            // Input sort order: meter(1200) -> ember(500, 2 slots horizontally) -> item(10)
            assertEquals(4, category.inputSlots.size());
            assertSame(meterAdapter, category.inputSlots.get(0).adapter());
            assertEquals(4, category.inputSlots.get(0).x());
            assertSame(emberAdapter, category.inputSlots.get(1).adapter());
            assertEquals(14, category.inputSlots.get(1).x());
            assertEquals(0, category.inputSlots.get(1).y());
            assertSame(emberAdapter, category.inputSlots.get(2).adapter());
            assertEquals(30, category.inputSlots.get(2).x());
            assertEquals(0, category.inputSlots.get(2).y());
            assertSame(BuiltinJeiAdapters.ITEM, category.inputSlots.get(3).adapter());
            assertEquals(46, category.inputSlots.get(3).x());

            // Output sort order (ascending): ember(500) -> meter(1200)
            assertEquals(2, category.outputSlots.size());
            assertSame(emberAdapter, category.outputSlots.get(0).adapter());
            assertSame(meterAdapter, category.outputSlots.get(1).adapter());

            // Dynamic draw hook works without instanceof checks
            for (SlotLayout.Placed slot : category.inputSlots) {
                slot.adapter().drawDynamic(null, slot, recipe, HatchRole.INPUT);
            }
            for (SlotLayout.Placed slot : category.outputSlots) {
                slot.adapter().drawDynamic(null, slot, recipe, HatchRole.OUTPUT);
            }
            assertEquals(2, dynamicCalls.size());
            assertEquals("INPUT@4,0", dynamicCalls.get(0));
            assertTrue(dynamicCalls.get(1).startsWith("OUTPUT@"));

            // Hover tooltip works for custom adapter entry
            RecipeJeiEntry<?> entry = RecipeJeiEntry.from(new RecipeRequirement<>(emberType, HatchRole.INPUT, "50"));
            assertNotNull(entry);
            List<String> tips = new ArrayList<>();
            @SuppressWarnings("unchecked")
            RecipeJeiEntry<String> typed = (RecipeJeiEntry<String>) entry;
            typed.onJEIHoverTooltip(0, true, typed.getJEIIORequirements().get(0), tips);
            assertEquals(Collections.singletonList("in:ember:50"), tips);

            // Non-ingredient meter is excluded from IIngredients
            Map<String, Integer> calls = new HashMap<>();
            IIngredients recorder = (IIngredients) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {IIngredients.class}, (p, method, args) -> {
                        calls.put(method.getName() + ":" + args[0], ((List<?>) args[1]).size());
                        return null;
                    });
            new FlowRecipeWrapper(category, recipe, null).getIngredients(recorder);
            assertEquals(Integer.valueOf(1), calls.get("setInputLists:" + mezz.jei.api.ingredients.VanillaTypes.ITEM));
            assertEquals(1, calls.size());
        } finally {
            JeiResourceRegistry.global().unregister(emberId);
            JeiResourceRegistry.global().unregister(meterId);
        }
    }

    @Test
    public void wrapperTooltipCacheReusesEntriesAndInvalidatesWhenEnergyUnitChanges() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        ResourceLocation id = new ResourceLocation("mmceu", "cache_test");
        CompiledRecipe recipe = new CompiledRecipe.Builder(id, new ResourceLocation("mmceu", "r_cache"))
                .duration(100)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ENERGY,
                        HatchRole.INPUT,
                        new EnergyRequirementStack(1000, true),
                        true,
                        1,
                        "",
                        true,
                        false))
                .build(types::ordinalOf);

        com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit prev =
                com.shiver.mmceu.core.config.MMCEUConfig.current.client.energyUnit;
        try {
            com.shiver.mmceu.core.config.MMCEUConfig.current.client.energyUnit =
                    com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit.FE;
            FlowRecipeWrapper wrapper = new FlowRecipeWrapper(recipe);
            List<List<String>> first = wrapper.resolveTooltipGroups();
            List<List<String>> second = wrapper.resolveTooltipGroups();
            assertSame(first, second);

            com.shiver.mmceu.core.config.MMCEUConfig.current.client.energyUnit =
                    com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit.IC2_EU;
            List<List<String>> afterSwitch = wrapper.resolveTooltipGroups();
            assertNotSame(first, afterSwitch);
            assertSame(afterSwitch, wrapper.resolveTooltipGroups());
        } finally {
            com.shiver.mmceu.core.config.MMCEUConfig.current.client.energyUnit = prev;
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void multipleAdaptersSharingSameIngredientTypeDoNotOverwriteSlotsOrTooltips() {
        ResourceLocation catalystItemId = new ResourceLocation("mmceu", "test_item_adapter");
        com.shiver.mmceu.api.resource.ResourceType<String, String, Object> catalystType =
                dummyResourceType(catalystItemId);

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        types.register(catalystType);

        JeiResourceAdapter<ItemStack> catalystAdapter = new JeiResourceAdapter<ItemStack>() {
            private final SlotLayout layout = SlotLayout.simple(18, 1, 200);

            @Override
            public ResourceLocation resourceId() {
                return catalystItemId;
            }

            @Override
            public Class<ItemStack> ingredientClass() {
                return ItemStack.class;
            }

            @Override
            public SlotLayout layout() {
                return layout;
            }

            @Override
            public RecipeJeiEntry<ItemStack> createEntry(RecipeRequirement<?, ?, ?> req) {
                ItemStack stack = new ItemStack(Items.DIAMOND, 1);
                return new RecipeJeiEntry<ItemStack>(req, this) {
                    @Override
                    public List<ItemStack> getJEIIORequirements() {
                        return Collections.singletonList(stack);
                    }

                    @Override
                    public void onJEIHoverTooltip(
                            int slotIndex, boolean input, ItemStack ingredient, List<String> tooltip) {
                        tooltip.add("custom_adapter:" + req.stack + ":" + slotIndex);
                    }
                };
            }
        };

        JeiResourceRegistry.global().register(catalystAdapter);
        try {
            ResourceLocation machineId = new ResourceLocation("mmceu", "shared_type_machine");
            // Recipe 1 has 2 custom-adapter inputs + 1 regular item input (forces 2 layout slots for custom adapter)
            CompiledRecipe fullRecipe = new CompiledRecipe.Builder(machineId, new ResourceLocation("mmceu", "r_full"))
                    .duration(40)
                    .add(new RecipeRequirement<>(catalystType, HatchRole.INPUT, "c0"))
                    .add(new RecipeRequirement<>(catalystType, HatchRole.INPUT, "c1"))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.INPUT,
                            new ItemRequirementStack(Items.IRON_INGOT, 0, 1),
                            false,
                            0.5f,
                            "",
                            true,
                            false))
                    .build(types::ordinalOf);
            // Recipe 2 has only 1 custom-adapter input + 1 regular item input (tests sparse slot alignment!)
            CompiledRecipe sparseRecipe = new CompiledRecipe.Builder(
                            machineId, new ResourceLocation("mmceu", "r_sparse"))
                    .duration(40)
                    .add(new RecipeRequirement<>(catalystType, HatchRole.INPUT, "only_one"))
                    .add(new RecipeRequirement<>(
                            BuiltinResources.ITEM,
                            HatchRole.INPUT,
                            new ItemRequirementStack(Items.GOLD_INGOT, 0, 1),
                            false,
                            0.5f,
                            "",
                            true,
                            false))
                    .build(types::ordinalOf);

            FlowRecipeCategory category = new FlowRecipeCategory(
                    FlowRecipeCategory.uidFor(machineId, ""),
                    "Shared",
                    null,
                    null,
                    machineId,
                    ItemStack.EMPTY,
                    null,
                    Arrays.asList(fullRecipe, sparseRecipe));

            // Layout keeps adapters separate: 2 catalyst slots (sortOrder=200) then 1 item slot (sortOrder=10)
            assertEquals(3, category.inputSlots.size());
            assertSame(catalystAdapter, category.inputSlots.get(0).adapter());
            assertSame(catalystAdapter, category.inputSlots.get(1).adapter());
            assertSame(BuiltinJeiAdapters.ITEM, category.inputSlots.get(2).adapter());

            List<Integer> initIndices = new ArrayList<>();
            Map<Integer, List<ItemStack>> boundBySlot = new HashMap<>();
            List<mezz.jei.api.gui.ITooltipCallback<ItemStack>> callbacks = new ArrayList<>();

            mezz.jei.api.gui.IGuiIngredientGroup<ItemStack> itemGroup =
                    (mezz.jei.api.gui.IGuiIngredientGroup<ItemStack>) Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {mezz.jei.api.gui.IGuiIngredientGroup.class},
                            (p, m, args) -> {
                                if ("init".equals(m.getName())) {
                                    initIndices.add((Integer) args[0]);
                                } else if ("set".equals(m.getName())
                                        && args.length == 2
                                        && args[0] instanceof Integer) {
                                    boundBySlot.put((Integer) args[0], (List<ItemStack>) args[1]);
                                } else if ("addTooltipCallback".equals(m.getName())) {
                                    callbacks.add((mezz.jei.api.gui.ITooltipCallback<ItemStack>) args[0]);
                                }
                                return null;
                            });
            mezz.jei.api.gui.IRecipeLayout layout = (mezz.jei.api.gui.IRecipeLayout) Proxy.newProxyInstance(
                    getClass().getClassLoader(),
                    new Class<?>[] {mezz.jei.api.gui.IRecipeLayout.class},
                    (p, m, args) -> {
                        if ("getIngredientsGroup".equals(m.getName())
                                && args[0] == mezz.jei.api.ingredients.VanillaTypes.ITEM) {
                            return itemGroup;
                        }
                        return null;
                    });
            IIngredients empty = (IIngredients) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {IIngredients.class}, (p, m, args) -> null);

            category.setRecipe(layout, new FlowRecipeWrapper(category, sparseRecipe, null), empty);

            // Unified sequential slot indices 0, 1, 2 (no 0, 0 collision!) and single tooltip callback
            assertEquals(Arrays.asList(0, 1, 2), initIndices);
            assertEquals(1, callbacks.size());

            // Slot 0 gets catalystAdapter entry, slot 1 remains empty, slot 2 gets ITEM entry (no shifting!)
            assertEquals(Items.DIAMOND, boundBySlot.get(0).get(0).getItem());
            assertFalse(boundBySlot.containsKey(1));
            assertEquals(Items.GOLD_INGOT, boundBySlot.get(2).get(0).getItem());

            // Tooltip callback dispatches each slot to its exact bound entry
            List<String> tip0 = new ArrayList<>();
            callbacks.get(0).onTooltip(0, true, boundBySlot.get(0).get(0), tip0);
            assertEquals(Collections.singletonList("custom_adapter:only_one:0"), tip0);

            List<String> tip1 = new ArrayList<>();
            callbacks.get(0).onTooltip(1, true, ItemStack.EMPTY, tip1);
            assertTrue(tip1.isEmpty());

            List<String> tip2 = new ArrayList<>();
            callbacks.get(0).onTooltip(2, true, boundBySlot.get(2).get(0), tip2);
            assertTrue(tip2.contains("tooltip.machinery.chance.in"));
        } finally {
            JeiResourceRegistry.global().unregister(catalystItemId);
        }
    }

    private static com.shiver.mmceu.api.resource.ResourceType<String, String, Object> dummyResourceType(
            ResourceLocation id) {
        return new com.shiver.mmceu.api.resource.ResourceType<String, String, Object>() {
            @Override
            public ResourceLocation id() {
                return id;
            }

            @Override
            public Class<Object> handlerClass() {
                return Object.class;
            }

            @Override
            public void collectIndexKeys(String requirementStack, java.util.function.Consumer<String> keySink) {}

            @Override
            public com.shiver.mmceu.api.resource.ResourceLedgerView<String, String> createLedgerView() {
                throw new UnsupportedOperationException();
            }

            @Override
            public void accumulateIntoLedger(
                    Object handler, com.shiver.mmceu.api.resource.ResourceLedgerView<String, String> ledger) {}

            @Override
            public int computeMaxInputParallel(
                    String costPerOp,
                    int cap,
                    com.shiver.mmceu.api.resource.ResourceLedgerView<String, String> ledger) {
                return 0;
            }

            @Override
            public int computeMaxOutputParallel(String outPerOp, int cap, List<Object> outputHandlers) {
                return 0;
            }

            @Override
            public boolean reserveInput(
                    String costPerOp,
                    int parallel,
                    List<Object> inputHandlers,
                    com.shiver.mmceu.api.resource.TransactionLog tx) {
                return false;
            }

            @Override
            public boolean reserveOutput(
                    String outPerOp,
                    int parallel,
                    List<Object> outputHandlers,
                    com.shiver.mmceu.api.resource.TransactionLog tx) {
                return false;
            }

            @Override
            public void writeStack(io.netty.buffer.ByteBuf buf, String stack) {}

            @Override
            public String readStack(io.netty.buffer.ByteBuf buf) {
                return "";
            }
        };
    }
}
