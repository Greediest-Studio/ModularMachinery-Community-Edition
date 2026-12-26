package com.shiver.mmceu;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.jei.FlowRecipeWrapper;
import com.shiver.mmceu.client.renderer.geo.GeckoSupport;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternProviderTile;
import com.shiver.mmceu.compat.ae2.pattern.PatternSlotTable;
import com.shiver.mmceu.compat.crafttweaker.value.GeoMachineModel;
import com.shiver.mmceu.compat.magic.MagicResourceType;
import com.shiver.mmceu.compat.magic.tile.PktStarlight;
import com.shiver.mmceu.core.command.CommandDiagnose;
import com.shiver.mmceu.core.network.PktAssemblyReport;
import com.shiver.mmceu.core.network.PktPerformanceReport;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import com.shiver.mmceu.mixin.minecraft.MixinRenderGlobal;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import mezz.jei.api.gui.IGuiFluidStackGroup;
import mezz.jei.api.gui.IGuiItemStackGroup;
import mezz.jei.api.gui.IRecipeLayout;
import mezz.jei.api.gui.ITooltipCallback;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Test;

public class PreReleaseHardeningTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static byte[] readClassBytes(Class<?> type) throws Exception {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull("Missing class resource " + resource, in);
            return in.readAllBytes();
        }
    }

    private static void assertNoTypeReference(Class<?> type, String forbiddenDotPrefix) throws Exception {
        for (Field f : type.getDeclaredFields()) {
            assertFalse(
                    type.getName() + " field " + f.getName() + " leaks " + forbiddenDotPrefix,
                    f.getType().getName().startsWith(forbiddenDotPrefix));
        }
        for (Constructor<?> c : type.getDeclaredConstructors()) {
            for (Class<?> p : c.getParameterTypes()) {
                assertFalse(
                        type.getName() + " ctor leaks " + forbiddenDotPrefix,
                        p.getName().startsWith(forbiddenDotPrefix));
            }
        }
        for (Method m : type.getDeclaredMethods()) {
            assertFalse(
                    type.getName() + " method " + m.getName() + " return leaks " + forbiddenDotPrefix,
                    m.getReturnType().getName().startsWith(forbiddenDotPrefix));
            for (Class<?> p : m.getParameterTypes()) {
                assertFalse(
                        type.getName() + " method " + m.getName() + " param leaks " + forbiddenDotPrefix,
                        p.getName().startsWith(forbiddenDotPrefix));
            }
        }
        String internalPrefix = forbiddenDotPrefix.replace('.', '/');
        String raw = new String(readClassBytes(type), StandardCharsets.ISO_8859_1);
        assertFalse(type.getName() + " bytecode directly references " + internalPrefix, raw.contains(internalPrefix));
    }

    @Test
    public void serverHatchAndControllerLogicAvoidsClientAndOptionalApis() throws Exception {
        for (Class<?> type : Arrays.asList(
                com.shiver.mmceu.hatch.BlockHatch.class,
                com.shiver.mmceu.hatch.TileHatch.class,
                com.shiver.mmceu.machine.TileController.class,
                com.shiver.mmceu.machine.BlockController.class,
                com.shiver.mmceu.machine.component.StructureHandle.class,
                com.shiver.mmceu.machine.component.HatchBusIndex.class)) {
            for (String dependency : Arrays.asList(
                    "net.minecraft.client.",
                    "net.minecraftforge.client.",
                    "com.shiver.mmceu.client.",
                    "com.shiver.mmceu.compat.",
                    "mekanism.",
                    "appeng.",
                    "crafttweaker.",
                    "com.rwtema.")) {
                assertNoTypeReference(type, dependency);
            }
        }
    }

    @Test
    public void s2cPacketsDoNotLeakClientClassesInOuterClass() throws Exception {
        for (Class<?> packet : Arrays.asList(PktAssemblyReport.class, PktPerformanceReport.class, PktStarlight.class)) {
            assertNoTypeReference(packet, "net.minecraft.client.");
        }
    }

    @Test
    public void geckoOptionalEntrypointsDoNotLinkGeckoLibDirectly() throws Exception {
        assertFalse(
                "Headless test environment without loaded FML mod list should report GeckoLib unavailable",
                GeckoSupport.available());
        assertNoTypeReference(GeckoSupport.class, "software.bernie.geckolib3.");
        assertNoTypeReference(GeckoSupport.class, "net.minecraft.client.");

        for (Class<?> entry : Arrays.asList(
                MMCEUClientProxy.class,
                MixinRenderGlobal.class,
                GeoMachineModel.class,
                com.shiver.mmceu.client.renderer.StructureVisibility.class,
                com.shiver.mmceu.client.preview.render.PreviewRenderEngine.class)) {
            assertNoTypeReference(entry, "software.bernie.geckolib3.");
            assertNoTypeReference(entry, "com.shiver.mmceu.client.renderer.geo.GeoModelRegistry");
            assertNoTypeReference(entry, "com.shiver.mmceu.client.renderer.geo.GeckoControllerPipeline");
            assertNoTypeReference(entry, "com.shiver.mmceu.compat.crafttweaker.GeckoModelEventBridge");
        }
    }

    private static final class CapturingWorld extends World {
        final List<ItemStack> dropped = new ArrayList<>();
        net.minecraft.tileentity.TileEntity tile;
        net.minecraft.block.state.IBlockState state = Blocks.AIR.getDefaultState();

        @Override
        public net.minecraft.block.state.IBlockState getBlockState(BlockPos pos) {
            return state;
        }

        @Override
        public net.minecraft.tileentity.TileEntity getTileEntity(BlockPos pos) {
            return tile;
        }

        CapturingWorld() {
            super(null, new WorldInfo(new NBTTagCompound()), new WorldProviderSurface(), new Profiler(), false);
        }

        @Override
        protected IChunkProvider createChunkProvider() {
            return null;
        }

        @Override
        protected boolean isChunkLoaded(int x, int z, boolean allowEmpty) {
            return true;
        }

        @Override
        public boolean spawnEntity(Entity entityIn) {
            if (entityIn instanceof EntityItem entityItem) {
                dropped.add(entityItem.getItem().copy());
            }
            return true;
        }
    }

    @Test
    public void staleControllerUpdatesCannotReplaceTheMachineAtTheSamePosition() {
        try (var fixture = new com.shiver.mmceu.machine.ControllerFixture(1, 2, 0)) {
            var world = new CapturingWorld();
            var block =
                    com.shiver.mmceu.machine.BlockController.dedicated(fixture.definition.meta.id, "Test", 0, false);
            world.state = block.getDefaultState();
            var tile = new com.shiver.mmceu.machine.TileController(
                    fixture.definition,
                    net.minecraft.util.EnumFacing.NORTH,
                    fixture.types,
                    new com.shiver.mmceu.machine.ControllerFixture.Driver(),
                    false);
            tile.setWorld(world);
            var original = tile.structure();
            var tag = tile.getUpdateTag();
            var other = tag.copy();
            other.setString("Machine", "mmceu:another");
            tile.handleUpdateTag(other);
            var factory = tag.copy();
            factory.setBoolean("FactoryController", true);
            tile.handleUpdateTag(factory);
            var west = tag.copy();
            west.setInteger("Facing", net.minecraft.util.EnumFacing.WEST.getHorizontalIndex());
            tile.handleUpdateTag(west);
            assertSame(original, tile.structure());
            assertFalse(tile.isFactoryMachine());
            assertEquals(net.minecraft.util.EnumFacing.NORTH, tile.facing());
            var owner = java.util.UUID.randomUUID();
            tag.setUniqueId("OwnerUUID", owner);
            tile.handleUpdateTag(tag);
            assertEquals(owner, tile.ownerUuid());
        }
    }

    @Test
    public void controllerDropsRestoreOriginalOwnerAndPreserveOtherDrops() {
        var world = new CapturingWorld();
        var owner = java.util.UUID.randomUUID();
        var blockItems = net.minecraftforge.registries.GameData.getBlockItemMap();
        for (var block : Arrays.asList(
                new com.shiver.mmceu.machine.BlockControllerBase(),
                com.shiver.mmceu.machine.BlockController.dedicated(
                        new ResourceLocation("mmceu:owner_test"), "Test", 0, false),
                com.shiver.mmceu.machine.BlockController.dedicated(
                        new ResourceLocation("mmceu:owner_test"), "Test", 0, true))) {
            var item = new net.minecraft.item.ItemBlock(block);
            blockItems.put(block, item);
            try {
                var original = new com.shiver.mmceu.machine.TileController();
                original.setOwner(owner, "Alice");
                world.tile = original;
                var drops = net.minecraft.util.NonNullList.<ItemStack>create();
                drops.add(new ItemStack(Items.APPLE));
                block.getDrops(drops, world, BlockPos.ORIGIN, block.getDefaultState(), 0);
                assertEquals(2, drops.size());
                assertFalse(drops.get(0).hasTagCompound());
                assertSame(item, drops.get(1).getItem());
                if (!(block instanceof com.shiver.mmceu.machine.BlockController)) {
                    assertFalse(drops.get(1).hasTagCompound());
                    continue;
                }
                assertEquals(owner.toString(), drops.get(1).getTagCompound().getString("owner"));
                var restored = new com.shiver.mmceu.machine.TileController();
                world.tile = restored;
                block.onBlockPlacedBy(world, BlockPos.ORIGIN, block.getDefaultState(), null, drops.get(1));
                assertEquals(owner, restored.ownerUuid());
                drops.get(1).getTagCompound().setString("owner", "invalid");
                assertNull(com.shiver.mmceu.machine.BlockController.stackOwner(drops.get(1)));
            } finally {
                blockItems.remove(block);
            }
        }
    }

    @Test
    public void patternProviderDropContentsDropsPatternsSingleSharedAndIsolatedBuffersAndClearsAll() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        AE2CompatPlugin ae2 = new AE2CompatPlugin(false);
        ae2.registerResources(types);
        ae2.registerHatches(hatches);

        HatchSpec spec = hatches.getById("mmceu:me_pattern_provider");
        com.shiver.mmceu.hatch.BlockHatch block = new com.shiver.mmceu.hatch.BlockHatch(spec);
        PatternProviderTile tile = new PatternProviderTile(spec);
        MEPatternProviderBehavior prov = tile.behavior(MEPatternProviderBehavior.class);
        assertNotNull(prov);
        PatternSlotTable table = prov.table();

        ItemStack encodedPattern = new ItemStack(Items.PAPER, 1);
        NBTTagCompound patTag = new NBTTagCompound();
        patTag.setString("PatternId", "iron_to_gold");
        encodedPattern.setTagCompound(patTag);
        tile.patternInventory().setStackInSlot(0, encodedPattern);
        assertFalse(tile.patternInventory().getStackInSlot(0).isEmpty());
        assertTrue(tile.patternInventory().isItemValid(0, new ItemStack(new FakePatternItem(), 1)));

        table.singleItems().setStackInSlot(0, new ItemStack(Items.REDSTONE, 12));
        table.sharedItems().setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 100));
        table.pushItem(1, new ItemStack(Items.GOLD_INGOT, 17));
        table.pushItem(4, new ItemStack(Items.DIAMOND, 9));

        CapturingWorld world = new CapturingWorld();
        BlockPos pos = new BlockPos(10, 64, -5);
        tile.dropContents(world, pos);
        assertTrue(world.dropped.isEmpty());

        ItemStack drop = block.createDropStack(tile);
        assertTrue(drop.hasTagCompound());
        PatternProviderTile restored = new PatternProviderTile(spec);
        restored.readDropNbt(drop.getTagCompound());
        ItemStack restoredPattern = restored.patternInventory().getStackInSlot(0);
        assertSame(Items.PAPER, restoredPattern.getItem());
        assertEquals("iron_to_gold", restoredPattern.getTagCompound().getString("PatternId"));
        assertEquals(
                12,
                restored.behavior(MEPatternProviderBehavior.class)
                        .table()
                        .singleItems()
                        .getSlotDirect(0)
                        .getCount());
        assertEquals(
                100,
                restored.behavior(MEPatternProviderBehavior.class)
                        .table()
                        .existingItems()
                        .getSlotDirect(0)
                        .getCount());
        assertEquals(
                17,
                restored.behavior(MEPatternProviderBehavior.class)
                        .table()
                        .get(1)
                        .itemStorage()
                        .getSlotDirect(0)
                        .getCount());
        assertEquals(
                9,
                restored.behavior(MEPatternProviderBehavior.class)
                        .table()
                        .get(4)
                        .itemStorage()
                        .getSlotDirect(0)
                        .getCount());
    }

    private static final class FakePatternItem extends Item implements appeng.api.implementations.ICraftingPatternItem {
        @Override
        public appeng.api.networking.crafting.ICraftingPatternDetails getPatternForItem(ItemStack is, World w) {
            return null;
        }
    }

    @Test
    public void smartInterfacesAttachGroupInputBehaviorAndConfigureIndependently() throws Exception {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);

        assertNull(hatches.getById("mmceu:smart_interface_string"));
        for (String id : Arrays.asList("mmceu:smart_interface")) {
            HatchSpec spec = hatches.getById(id);
            assertNotNull(spec);
            TileHatchStatic tile = new TileHatchStatic(spec);
            SmartInterfaceBehavior smart = tile.behavior(SmartInterfaceBehavior.class);
            GroupInputBehavior group = tile.behavior(GroupInputBehavior.class);
            assertNotNull(id + " must have SmartInterfaceBehavior", smart);
            assertNotNull(id + " must have GroupInputBehavior", group);

            HatchContainer container = new HatchContainer(tile, new InventoryPlayer(null));
            @SuppressWarnings({"rawtypes", "unchecked"})
            Class<? extends Enum> kindClass =
                    (Class<? extends Enum>) Class.forName("com.shiver.mmceu.client.gui.container.HatchAction$Kind");
            @SuppressWarnings("unchecked")
            Object controlKind = Enum.valueOf(kindClass, "CONTROL");
            Method change =
                    HatchContainer.class.getDeclaredMethod("change", kindClass, int.class, int.class, ItemStack.class);
            change.setAccessible(true);
            Method changeText = HatchContainer.class.getDeclaredMethod("changeText", int.class, String.class);
            changeText.setAccessible(true);

            changeText.invoke(container, 0, "heat");
            change.invoke(container, controlKind, 2, Float.floatToRawIntBits(42.5f), ItemStack.EMPTY);
            assertEquals("Setting smart value must not change groupId", 0, group.groupId());
            assertFalse("Setting smart value must not change isolated flag", group.isolated());

            change.invoke(container, controlKind, 1, 7, ItemStack.EMPTY);
            change.invoke(container, controlKind, 3, 1, ItemStack.EMPTY);
            assertEquals(7, group.groupId());
            assertTrue(group.isolated());

            assertEquals("heat", smart.typeKey());
            assertEquals(42.5f, smart.value(), 1e-5f);

            Method statusMethod = HatchContainer.class.getDeclaredMethod("status");
            statusMethod.setAccessible(true);
            NBTTagCompound status = (NBTTagCompound) statusMethod.invoke(container);
            assertEquals(7, status.getInteger("GroupId"));
            assertTrue(status.getBoolean("GroupIsolated"));
            assertEquals("heat", status.getString("SmartType"));

            TileHatchStatic restored = new TileHatchStatic(spec);
            restored.readFromNBT(tile.writeToNBT(new NBTTagCompound()));
            assertEquals(7, restored.behavior(GroupInputBehavior.class).groupId());
            assertTrue(restored.behavior(GroupInputBehavior.class).isolated());
            assertEquals("heat", restored.behavior(SmartInterfaceBehavior.class).typeKey());
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    public void jeiShowsNegativeMagicLowerBoundAndHidesRawNbtWithoutAdvancedTooltips() throws Exception {
        Method optionsMethod = FlowRecipeWrapper.class.getDeclaredMethod(
                "options", RecipeRequirement.class, java.util.function.BiFunction.class);
        optionsMethod.setAccessible(true);
        java.util.function.BiFunction<String, Object[], String> tr = (k, a) -> k + Arrays.toString(a);

        MagicResourceType aura = MagicResourceType.of("aura");
        RecipeRequirement<?, ?, ?> negBound =
                new RecipeRequirement<>(aura, HatchRole.INPUT, aura.cost("overworld", 100, -500, Integer.MAX_VALUE));
        List<String> negTips = (List<String>) optionsMethod.invoke(null, negBound, tr);
        assertTrue(
                "Negative lower bound must be shown: " + negTips,
                negTips.stream().anyMatch(s -> s.contains("jei.mmceu.bounds[-500, 2147483647]")));

        RecipeRequirement<?, ?, ?> unbounded = new RecipeRequirement<>(
                aura, HatchRole.INPUT, aura.cost("overworld", 100, Integer.MIN_VALUE, Integer.MAX_VALUE));
        List<String> unboundedTips = (List<String>) optionsMethod.invoke(null, unbounded, tr);
        assertFalse(
                "Unbounded magic cost should not show bounds: " + unboundedTips,
                unboundedTips.stream().anyMatch(s -> s.contains("jei.mmceu.bounds")));

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setString("secret_nbt", "very_long_payload");
        ItemStack nbtItem = new ItemStack(Items.IRON_INGOT, 1);
        nbtItem.setTagCompound(tag.copy());
        FluidStack nbtFluid = new FluidStack(FluidRegistry.WATER, 1000, tag.copy());
        ResourceLocation id = new ResourceLocation("mmceu", "nbt_test");
        CompiledRecipe recipe = new CompiledRecipe.Builder(id, id)
                .add(new RecipeRequirement<>(
                        BuiltinResources.ITEM,
                        HatchRole.INPUT,
                        new ItemRequirementStack(Items.IRON_INGOT, 0, tag.copy(), 1)))
                .add(new RecipeRequirement<>(
                        BuiltinResources.FLUID,
                        HatchRole.INPUT,
                        new FluidRequirementStack(FluidRegistry.WATER, tag.copy(), 1000)))
                .build(types::ordinalOf);
        FlowRecipeWrapper wrapper = new FlowRecipeWrapper(recipe);

        AtomicReference<ITooltipCallback<ItemStack>> itemCb = new AtomicReference<>();
        AtomicReference<ITooltipCallback<FluidStack>> fluidCb = new AtomicReference<>();
        IGuiItemStackGroup itemGroup = (IGuiItemStackGroup) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IGuiItemStackGroup.class}, (p, m, args) -> {
                    if ("addTooltipCallback".equals(m.getName())) {
                        itemCb.set((ITooltipCallback<ItemStack>) args[0]);
                    }
                    return null;
                });
        IGuiFluidStackGroup fluidGroup = (IGuiFluidStackGroup) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IGuiFluidStackGroup.class}, (p, m, args) -> {
                    if ("addTooltipCallback".equals(m.getName())) {
                        fluidCb.set((ITooltipCallback<FluidStack>) args[0]);
                    }
                    return null;
                });
        IRecipeLayout layout = (IRecipeLayout) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {IRecipeLayout.class}, (p, m, args) -> {
                    if ("getItemStacks".equals(m.getName())) {
                        return itemGroup;
                    }
                    if ("getFluidStacks".equals(m.getName())) {
                        return fluidGroup;
                    }
                    return null;
                });

        Method bind = FlowRecipeWrapper.class.getDeclaredMethod(
                "bindJeiSlots", IRecipeLayout.class, mezz.jei.api.gui.IDrawable.class);
        bind.setAccessible(true);
        bind.invoke(wrapper, layout, null);
        assertNotNull(itemCb.get());
        assertNotNull(fluidCb.get());

        List<String> itemTips = new ArrayList<>();
        itemCb.get().onTooltip(0, true, nbtItem, itemTips);
        assertFalse(
                "Item callback should not append raw NBT when F3+H is off: " + itemTips,
                itemTips.stream().anyMatch(s -> s.contains("secret_nbt")));

        List<String> fluidTips = new ArrayList<>();
        fluidCb.get().onTooltip(0, true, nbtFluid, fluidTips);
        assertFalse(
                "Fluid callback should not append raw NBT when F3+H is off: " + fluidTips,
                fluidTips.stream().anyMatch(s -> s.contains("secret_nbt")));
    }

    @Test
    public void commandDiagnoseFormatsPercentDetailWithoutException() {
        ITextComponent custom = CommandDiagnose.formatCause("craftcheck.failure.custom", "能量不足 50% (需要 100% 稳定度)");
        String text = custom.getUnformattedText();
        assertTrue(text, text.contains("能量不足 50% (需要 100% 稳定度)"));
        List<ITextComponent> siblings = custom.getSiblings();
        assertTrue(
                "Custom detail must use TextComponentString",
                siblings.get(siblings.size() - 1) instanceof TextComponentString);

        for (String key : Arrays.asList(
                "mmceu.failure.heat",
                "craftcheck.failure.item",
                "script.cancelled",
                "item.coal.name",
                "fluid.water",
                "gas.hydrogen",
                "jei.mmceu.mana")) {
            ITextComponent translated = CommandDiagnose.formatCause("craftcheck.failure.generic", key);
            List<ITextComponent> translatedSiblings = translated.getSiblings();
            assertTrue(
                    "Translation key " + key + " must use TextComponentTranslation",
                    translatedSiblings.get(translatedSiblings.size() - 1) instanceof TextComponentTranslation);
        }
    }
}
