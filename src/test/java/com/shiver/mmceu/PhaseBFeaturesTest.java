package com.shiver.mmceu;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.compat.top.TopContext;
import com.shiver.mmceu.compat.top.TopSectionChain;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.block.TileCasing;
import com.shiver.mmceu.core.command.CommandReload;
import com.shiver.mmceu.core.command.CommandSyntax;
import com.shiver.mmceu.core.command.MMCEUCommands;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.item.ConstructSelection;
import com.shiver.mmceu.core.network.PktSyncSelection;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.core.registry.RegistrySnapshotCompiler;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.ParallelBehavior;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.LoadReport;
import com.shiver.mmceu.recipe.loader.MachineDefinitionIR;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ITickable;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class PhaseBFeaturesTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void b1FactoryControllerAndDedicatedControllerDiscoveryWork() throws Exception {
        assertEquals(
                new ResourceLocation("mmceu", "blockfactorycontroller"),
                ModContent.FACTORY_CONTROLLER.getRegistryName());
        assertFalse(ModContent.FACTORY_CONTROLLER instanceof net.minecraft.item.ItemBlock);
        assertFalse(ModContent.CONTROLLER.hasTileEntity(ModContent.CONTROLLER.getDefaultState()));

        Path tmp = Files.createTempDirectory("mmceu-b1-dedicated");
        Files.write(
                tmp.resolve("basic.json"),
                """
                {
                  "registryname": "basic_smelter",
                  "localizedname": "Basic Smelter",
                  "color": "FF8800",
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(
                tmp.resolve("dual.json"),
                """
                {
                  "registryname": "dual_reactor",
                  "localizedname": "Dual Reactor",
                  "color": "#00CCFF",
                  "has-factory": true,
                  "max-threads": 4,
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(
                tmp.resolve("factory_only.json"),
                """
                {
                  "registryname": "mega_factory",
                  "localizedname": "Mega Factory",
                  "factory-only": true,
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(
                tmp.resolve("opt_out.json"),
                """
                {
                  "registryname": "hidden_machine",
                  "generate-controller": false,
                  "parts": [{"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}]
                }
                """
                        .getBytes(StandardCharsets.UTF_8));

        List<BlockController> discovered = ModContent.scanDedicatedControllers(tmp);
        Map<ResourceLocation, BlockController> byId = new HashMap<>();
        for (BlockController bc : discovered) {
            byId.put(bc.getRegistryName(), bc);
        }

        assertEquals(5, discovered.size());
        assertTrue(byId.containsKey(new ResourceLocation("mmceu", "basic_smelter_controller")));
        assertFalse(byId.containsKey(new ResourceLocation("mmceu", "basic_smelter_factory_controller")));
        assertEquals(
                0xFF8800,
                byId.get(new ResourceLocation("mmceu", "basic_smelter_controller"))
                        .defaultColor());

        assertTrue(byId.containsKey(new ResourceLocation("mmceu", "dual_reactor_controller")));
        assertTrue(byId.containsKey(new ResourceLocation("mmceu", "dual_reactor_factory_controller")));
        assertTrue(byId.get(new ResourceLocation("mmceu", "dual_reactor_factory_controller"))
                .isFactory());
        assertEquals(
                0x00CCFF,
                byId.get(new ResourceLocation("mmceu", "dual_reactor_factory_controller"))
                        .defaultColor());

        assertFalse(byId.containsKey(new ResourceLocation("mmceu", "mega_factory_controller")));
        assertTrue(byId.containsKey(new ResourceLocation("mmceu", "mega_factory_factory_controller")));
        assertTrue(byId.containsKey(new ResourceLocation("mmceu", "hidden_machine_controller")));

        try (ControllerFixture f = new ControllerFixture(1, 3, 6)) {
            BlockController dedicated = BlockController.dedicated(f.definition.meta.id, "Test Machine", 0x336699, true);
            TileController early = dedicated.createTileEntity(
                    null, dedicated.getDefaultState().withProperty(BlockController.FACING, EnumFacing.SOUTH));
            assertNull(early.structure());
            assertTrue(early.hasPendingNbt());

            MachineDefinitionIR ir = new MachineDefinitionIR(
                    "b1", f.definition.meta, f.definition.blueprint, f.definition.behavior, f.definition.visual);
            RegistrySnapshot snapshot = new RegistrySnapshotCompiler(f.types, new AdapterRegistry(), 1)
                    .compile(new DefinitionIRBundle.Builder().add(ir).build());
            early.onRegistryReloaded(snapshot);
            assertNotNull(early.structure());
            assertEquals(f.definition.meta.id, early.machineId());
            assertEquals(EnumFacing.SOUTH, early.facing());
            var container = new ControllerContainer(early, new InventoryPlayer(null));
            assertTrue(container.isFactory());
            assertEquals(36, container.inventorySlots.size());
        }
    }

    @Test
    public void b2ParallelEqualizerMultiTierControlHatchesAndStringSmartInterfaceWork() {
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);

        int[] expectedParallel = {4, 16, 64, 256, 512};
        String[] tiers = {"normal", "reinforced", "elite", "super", "ultimate"};
        for (int i = 0; i < tiers.length; i++) {
            HatchSpec spec = hatches.getById("mmceu:parallel_controller_" + tiers[i]);
            assertNotNull("Missing parallel tier " + tiers[i], spec);
            TileHatchStatic tile = new TileHatchStatic(spec);
            assertEquals(
                    expectedParallel[i], tile.behavior(ParallelBehavior.class).maxParallel());
        }

        int[] expectedSlots = {3, 6, 9, 12, 18};
        for (int i = 0; i < tiers.length; i++) {
            HatchSpec spec = hatches.getById("mmceu:upgrade_bus_" + tiers[i]);
            assertNotNull("Missing upgrade tier " + tiers[i], spec);
            assertEquals(expectedSlots[i], spec.guiSchema().filterCount());
            TileHatchStatic tile = new TileHatchStatic(spec);
            assertEquals(expectedSlots[i], tile.guiItemHandler().getSlots());
        }

        TileHatchStatic equalizerTile = new TileHatchStatic(hatches.getById("mmceu:parallel_equalizer_hatch"));
        try (ControllerFixture f = new ControllerFixture(1, 4, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .slot(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH)
                    .build();
            ControllerFixture.Driver drv = new ControllerFixture.Driver();
            TileController ctrl = new TileController(
                    new MachineDefinition(f.definition.meta, bp, f.definition.behavior, f.definition.visual),
                    EnumFacing.NORTH,
                    f.types,
                    drv);
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return f.getBlockState(x, y, z);
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    return equalizerTile;
                }
            };
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            assertTrue(ctrl.hatches().hasParallelEqualizer());
            equalizerTile
                    .behavior(com.shiver.mmceu.hatch.behavior.ParallelEqualizerBehavior.class)
                    .setEnabled(false);
            assertFalse(
                    "Disabling equalizer dynamically should update hasParallelEqualizer()",
                    ctrl.hatches().hasParallelEqualizer());
            equalizerTile
                    .behavior(com.shiver.mmceu.hatch.behavior.ParallelEqualizerBehavior.class)
                    .setEnabled(true);
            assertTrue(ctrl.hatches().hasParallelEqualizer());

            assertEquals(64, ExecutionSlotPool.equalizedParallelCap(ctrl.slots(), 64));
            assertEquals(10, ExecutionSlotPool.equalizedParallelCap(ctrl.slots(), 10));

            List<String> topLines = new ArrayList<>();
            TopSectionChain.defaults().appendController(ctrl, new TopContext(true, false, false), topLines::add);
            assertTrue(
                    "TOP should indicate parallel equalizer",
                    topLines.stream().anyMatch(l -> l.contains("top.mmceu.parallel_equalizer")));
            ctrl.detach();
        }

        assertNull(hatches.getById("mmceu:smart_interface_string"));
        HatchSpec smartSpec = hatches.getById("mmceu:smart_interface");
        TileHatchStatic smartTile = new TileHatchStatic(smartSpec);
        SmartInterfaceBehavior sb = smartTile.behavior(SmartInterfaceBehavior.class);
        sb.set("recipe_mode", 7.5f);
        assertEquals("recipe_mode", sb.typeKey());
        assertEquals(7.5f, sb.value(), 1e-5f);

        NBTTagCompound saved = smartTile.writeToNBT(new NBTTagCompound());
        TileHatchStatic loaded = new TileHatchStatic(smartSpec);
        loaded.readFromNBT(saved);
        assertEquals(
                "recipe_mode", loaded.behavior(SmartInterfaceBehavior.class).typeKey());
        assertEquals(7.5f, loaded.behavior(SmartInterfaceBehavior.class).value(), 1e-5f);

        HatchContainer container = new HatchContainer(loaded, new InventoryPlayer(null));
        assertEquals(7.5, container.syncedData().getDouble("SmartValue"), 1e-5);
        assertEquals("recipe_mode", container.syncedData().getString("SmartType"));

        HatchAction pkt = HatchAction.setText(5, 0, "turbo_mode");
        ByteBuf buf = Unpooled.buffer();
        pkt.toBytes(buf);
        HatchAction decoded = new HatchAction();
        decoded.fromBytes(buf);
        assertEquals(0, buf.readableBytes());
    }

    @Test
    public void b3CasingAutoColoringAndDyeColoringWorkWithoutTickOverhead() {
        BlockCasing casingBlock = new BlockCasing();
        TileCasing tile = (TileCasing) casingBlock.createTileEntity(null, casingBlock.getDefaultState());
        assertFalse("TileCasing must NOT be ITickable", ITickable.class.isAssignableFrom(TileCasing.class));
        assertEquals(TileCasing.UNDYED, tile.color());

        int redRgb = BlockCasing.dyeColorOf(new ItemStack(Items.DYE, 1, EnumDyeColor.RED.getDyeDamage()));
        assertEquals(EnumDyeColor.RED.getColorValue() & 0xFFFFFF, redRgb);
        assertEquals(-1, BlockCasing.dyeColorOf(new ItemStack(Items.IRON_INGOT)));

        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            StructureBlueprint bp = StructureBlueprint.builder()
                    .place(1, 0, 0, BlockMatcher.wildcard(casingBlock))
                    .build();
            MachineDefinition coloredDef = new MachineDefinition(
                    f.definition.meta,
                    bp,
                    f.definition.behavior,
                    new com.shiver.mmceu.structure.spec.MachineVisualSpec(null, false, null, 0x22AAFF));
            TileController ctrl =
                    new TileController(coloredDef, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());

            boolean[] broken = {false};
            StructureAccess world = new StructureAccess() {
                public boolean isChunkLoaded(int x, int z) {
                    return true;
                }

                public IBlockState getBlockState(int x, int y, int z) {
                    return broken[0] ? Blocks.AIR.getDefaultState() : casingBlock.getDefaultState();
                }

                public NBTTagCompound getTileNbt(int x, int y, int z) {
                    return null;
                }

                public Object getTileEntity(int x, int y, int z) {
                    return x == 1 && y == 0 && z == 0 ? tile : null;
                }
            };
            ctrl.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() > 0) {
                assertTrue(f.validator.tick(world) > 0);
            }
            assertEquals("Casing should auto-color to formed machine displayColor", 0x22AAFF, tile.color());

            tile.setManualColor(redRgb);
            assertEquals(redRgb, tile.color());
            NBTTagCompound tag = tile.writeToNBT(new NBTTagCompound());
            TileCasing restored = new TileCasing();
            restored.readFromNBT(tag);
            assertEquals(redRgb, restored.color());
            assertEquals(0x22AAFF, restored.machineColor());

            tile.clearManualColor();
            assertEquals(0x22AAFF, tile.color());
            boolean prevReset = MMCEUConfig.current.server.resetCasingColorOnUnform;
            try {
                MMCEUConfig.current.server.resetCasingColorOnUnform = true;
                broken[0] = true;
                f.validator.onBlockChanged(world, 1, 0, 0);
                assertEquals(TileCasing.UNDYED, tile.color());
            } finally {
                MMCEUConfig.current.server.resetCasingColorOnUnform = prevReset;
            }
            ctrl.detach();
        }
    }

    @Test
    public void b4ConstructSelectionExportPacketAndSyntaxCommandWork() throws Exception {
        var ctrlBlock = new com.shiver.mmceu.machine.BlockControllerBase();
        Map<BlockPos, IBlockState> blocks = new HashMap<>();
        blocks.put(
                new BlockPos(10, 64, 20),
                ctrlBlock.getDefaultState().withProperty(BlockController.FACING, EnumFacing.EAST));
        blocks.put(new BlockPos(11, 64, 20), Blocks.IRON_BLOCK.getDefaultState());
        blocks.put(new BlockPos(10, 65, 20), Blocks.GOLD_BLOCK.getDefaultState());

        ConstructSelection.ExportResult exported = ConstructSelection.export(
                (x, y, z) -> blocks.getOrDefault(new BlockPos(x, y, z), Blocks.AIR.getDefaultState()),
                new BlockPos(10, 64, 20),
                new BlockPos(11, 65, 20),
                "exported_east",
                "Exported East");
        assertEquals(2, exported.blockCount);
        assertEquals(EnumFacing.EAST, exported.controllerFacing);

        ConstructSelection.Selection sel =
                new ConstructSelection.Selection(new BlockPos(1, 2, 3), new BlockPos(4, 5, 6), -1);
        PktSyncSelection pkt = new PktSyncSelection(sel);
        ByteBuf buf = Unpooled.buffer();
        pkt.toBytes(buf);
        PktSyncSelection decoded = new PktSyncSelection();
        decoded.fromBytes(buf);
        assertEquals(new BlockPos(1, 2, 3), decoded.pos1());
        assertEquals(new BlockPos(4, 5, 6), decoded.pos2());
        assertEquals(-1, decoded.dimension());

        Path tmp = Files.createTempDirectory("mmceu-b4-syntax");
        Path machinery = Files.createDirectories(tmp.resolve("machinery"));
        Files.write(machinery.resolve("exported_east.json"), exported.json.getBytes(StandardCharsets.UTF_8));

        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        CommandSyntax.ValidationResult ok = CommandSyntax.validate(types, machinery);
        assertTrue("Expected clean syntax validation: " + ok.diagnostics, ok.valid());
        assertEquals(1, ok.machines);

        Files.write(
                machinery.resolve("broken_machine.json"),
                "{ \"registryname\": \"bad\", \"parts\": \"not_array\" }".getBytes(StandardCharsets.UTF_8));
        CommandSyntax.ValidationResult bad = CommandSyntax.validate(types, machinery);
        assertFalse(bad.valid());
        assertTrue(bad.errors >= 1);
        var holder = new com.shiver.mmceu.core.registry.RegistryHolder();
        var reload = new com.shiver.mmceu.core.registry.ReloadCoordinator(
                holder,
                types,
                new com.shiver.mmceu.recipe.adapter.AdapterRegistry(),
                2,
                () -> new com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader(types, 2)
                        .loadMachinery(machinery),
                () -> new com.shiver.mmceu.recipe.loader.DefinitionIRBundle.Builder().build());
        LoadReport partial = reload.reload();
        assertTrue(partial.diagnostics.toString(), partial.valid());
        assertTrue(partial.diagnostics.toString().contains("broken_machine.json"));
        assertEquals(1, holder.current().machines.size());
        assertEquals(holder.current().machines.keySet(), holder.current().books.keySet());
        var previous = holder.current();
        Files.write(machinery.resolve("exported_east.json"), new byte[] {'{'});
        assertFalse(reload.reload().valid());
        assertSame(previous, holder.current());

        MMCEUCommands tree = new MMCEUCommands(new CommandReload(s -> new LoadReport(Collections.emptyList())));
        assertTrue(tree.getUsage(null).contains("syntax"));
    }

    @Test
    public void b4LargeClipboardExportCompressesCleanlyBeyond32KB() {
        ConstructSelection.ExportResult exported = ConstructSelection.export(
                (x, y, z) -> Blocks.STONE.getDefaultState(),
                new BlockPos(0, 0, 0),
                new BlockPos(9, 4, 9),
                "large_box",
                "Large Box");
        assertEquals(500, exported.blockCount);
        int rawBytes = exported.json.getBytes(StandardCharsets.UTF_8).length;
        assertTrue("Expected JSON > 32767 bytes to test beyond PacketBufUtil limit, got " + rawBytes, rawBytes > 32767);

        com.shiver.mmceu.core.network.PktCopyToClipboard pkt =
                new com.shiver.mmceu.core.network.PktCopyToClipboard(exported.json);
        ByteBuf buf = Unpooled.buffer();
        pkt.toBytes(buf);
        assertTrue(
                "Expected gzip compression to shrink payload well below raw size", buf.readableBytes() < rawBytes / 4);
        com.shiver.mmceu.core.network.PktCopyToClipboard decoded =
                new com.shiver.mmceu.core.network.PktCopyToClipboard();
        decoded.fromBytes(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(exported.json, decoded.text());
    }

    @Test
    public void ironMachineBlocksUseMetalSoundsStonePickaxesAndTenBlastResistance() {
        net.minecraft.block.Block[] blocks = {
            new BlockCasing(),
            new com.shiver.mmceu.machine.BlockControllerBase(),
            new com.shiver.mmceu.hatch.BlockHatch(
                    HatchSpec.builder("metal_test").build()),
            new com.shiver.mmceu.core.block.BlockStatedComponent(
                    new net.minecraft.util.ResourceLocation("mmceu", "metal_component"), true)
        };
        for (net.minecraft.block.Block block : blocks) {
            for (var state : block.getBlockState().getValidStates()) {
                assertSame(net.minecraft.block.SoundType.METAL, block.getSoundType(state, null, null, null));
                assertEquals("pickaxe", block.getHarvestTool(state));
                assertEquals(1, block.getHarvestLevel(state));
            }
            assertTrue(block.getExplosionResistance(null) >= 10.0F);
        }
    }
}
