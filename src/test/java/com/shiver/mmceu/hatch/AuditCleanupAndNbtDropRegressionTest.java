package com.shiver.mmceu.hatch;

import static net.minecraftforge.fluids.FluidRegistry.WATER;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.recipe.RecipeRequirement;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.ae2.AE2CompatPlugin;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTile;
import com.shiver.mmceu.compat.ae2.bus.MEHatchTransferBehavior;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import com.shiver.mmceu.compat.ae2.pattern.PatternBlockingStateMachine;
import com.shiver.mmceu.compat.ae2.pattern.PatternProviderTile;
import com.shiver.mmceu.compat.crafttweaker.builder.MachineBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.GasRequirementStack;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidRequirementStack;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.component.ModifierLedger;
import com.shiver.mmceu.recipe.ParallelRecipeSolver;
import com.shiver.mmceu.recipe.RecipeExecution;
import com.shiver.mmceu.recipe.RecipeInventory;
import com.shiver.mmceu.recipe.RecipeQuery;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import com.shiver.mmceu.recipe.loader.RecipeDefinitionIR;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasRegistry;
import net.minecraft.entity.Entity;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.profiler.Profiler;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.WorldProviderSurface;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.storage.WorldInfo;
import net.minecraftforge.fluids.FluidStack;
import org.junit.BeforeClass;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class AuditCleanupAndNbtDropRegressionTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();

    private static Gas testGas;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        Gas existing = GasRegistry.getGas("mmceu_tx_excl_gas");
        testGas = existing != null ? existing : GasRegistry.register(new Gas("mmceu_tx_excl_gas", 0x55EEAA));
    }

    private static final class FakePatternItem extends Item implements appeng.api.implementations.ICraftingPatternItem {
        @Override
        public appeng.api.networking.crafting.ICraftingPatternDetails getPatternForItem(ItemStack is, World w) {
            return null;
        }
    }

    private static final class TileDropWorld extends World {
        final Map<BlockPos, TileEntity> tiles = new HashMap<>();
        final List<ItemStack> spawned = new ArrayList<>();

        TileDropWorld() {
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
        public net.minecraft.block.state.IBlockState getBlockState(BlockPos pos) {
            return net.minecraft.init.Blocks.AIR.getDefaultState();
        }

        @Override
        public void markChunkDirty(BlockPos pos, TileEntity unusedTileEntity) {}

        @Override
        public TileEntity getTileEntity(BlockPos pos) {
            return tiles.get(pos);
        }

        @Override
        public void setTileEntity(BlockPos pos, TileEntity tileEntityIn) {
            tiles.put(pos, tileEntityIn);
            if (tileEntityIn != null) {
                tileEntityIn.setPos(pos);
                tileEntityIn.setWorld(this);
            }
        }

        @Override
        public void removeTileEntity(BlockPos pos) {
            tiles.remove(pos);
        }

        @Override
        public boolean spawnEntity(Entity entity) {
            if (entity instanceof EntityItem item) {
                spawned.add(item.getItem().copy());
            }
            return true;
        }
    }

    @Test
    public void meItemBusesAndPatternProviderPreserveNbtOnBreakAndNeverDumpLooseItems() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        AE2CompatPlugin ae2 = new AE2CompatPlugin(false);
        ae2.registerResources(types);
        ae2.registerHatches(hatches);

        TileDropWorld world = new TileDropWorld();
        BlockPos pos = new BlockPos(4, 64, 4);

        HatchSpec inSpec = hatches.getById("mmceu:me_item_input");
        BlockHatch inBlock = new BlockHatch(inSpec);
        MEHatchTile emptyIn = new MEHatchTile(inSpec);
        world.setTileEntity(pos, emptyIn);
        NonNullList<ItemStack> emptyDrops = NonNullList.create();
        inBlock.getDrops(emptyDrops, world, pos, inBlock.getDefaultState(), 0);
        assertEquals(1, emptyDrops.size());
        assertFalse(emptyDrops.get(0).hasTagCompound());

        emptyIn.findStorageHandler(FlatItemStorage.class).setStackInSlot(0, new ItemStack(Items.IRON_INGOT, 10_000));
        emptyIn.behavior(MEHatchTransferBehavior.class).setItemFilter(0, new ItemStack(Items.IRON_INGOT, 512));
        emptyIn.behavior(GroupInputBehavior.class).setGroupId(9);
        emptyIn.behavior(GroupInputBehavior.class).setIsolated(true);

        NonNullList<ItemStack> inDrops = NonNullList.create();
        inBlock.getDrops(inDrops, world, pos, inBlock.getDefaultState(), 0);
        inBlock.breakBlock(world, pos, inBlock.getDefaultState());
        assertTrue("ME item input bus must not dump loose items on break", world.spawned.isEmpty());
        assertEquals(1, inDrops.size());
        assertTrue(inDrops.get(0).hasTagCompound());
        assertTrue(inDrops.get(0).getTagCompound().hasKey(BlockHatch.DROP_NBT_KEY, 10));

        MEHatchTile restoredIn = new MEHatchTile(inSpec);
        world.setTileEntity(pos, restoredIn);
        inBlock.onBlockPlacedBy(world, pos, inBlock.getDefaultState(), null, inDrops.get(0));
        assertEquals(
                10_000,
                restoredIn
                        .findStorageHandler(FlatItemStorage.class)
                        .getSlotDirect(0)
                        .getCount());
        assertEquals(
                512,
                restoredIn
                        .behavior(MEHatchTransferBehavior.class)
                        .itemFilters()
                        .getSlotDirect(0)
                        .getCount());
        assertEquals(9, restoredIn.behavior(GroupInputBehavior.class).groupId());
        assertTrue(restoredIn.behavior(GroupInputBehavior.class).isolated());

        HatchSpec outSpec = hatches.getById("mmceu:me_item_output");
        BlockHatch outBlock = new BlockHatch(outSpec);
        MEHatchTile outTile = new MEHatchTile(outSpec);
        outTile.findStorageHandler(FlatItemStorage.class).setStackInSlot(2, new ItemStack(Items.DIAMOND, 4096));
        outTile.behavior(MEHatchTransferBehavior.class).setOutputMaxStackSize(128);
        world.setTileEntity(pos, outTile);
        NonNullList<ItemStack> outDrops = NonNullList.create();
        outBlock.getDrops(outDrops, world, pos, outBlock.getDefaultState(), 0);
        outBlock.breakBlock(world, pos, outBlock.getDefaultState());
        assertTrue("ME item output bus must not dump loose items on break", world.spawned.isEmpty());
        assertEquals(1, outDrops.size());
        assertTrue(outDrops.get(0).hasTagCompound());

        MEHatchTile restoredOut = new MEHatchTile(outSpec);
        world.setTileEntity(pos, restoredOut);
        outBlock.onBlockPlacedBy(world, pos, outBlock.getDefaultState(), null, outDrops.get(0));
        assertEquals(
                4096,
                restoredOut
                        .findStorageHandler(FlatItemStorage.class)
                        .getSlotDirect(2)
                        .getCount());
        assertEquals(128, restoredOut.behavior(MEHatchTransferBehavior.class).outputMaxStackSize());

        HatchSpec provSpec = hatches.getById("mmceu:me_pattern_provider");
        BlockHatch provBlock = new BlockHatch(provSpec);
        PatternProviderTile provTile = new PatternProviderTile(provSpec);
        ItemStack pat0 = new ItemStack(Items.PAPER, 1);
        NBTTagCompound pat0Tag = new NBTTagCompound();
        pat0Tag.setString("Encoded", "slot0");
        pat0.setTagCompound(pat0Tag);
        ItemStack pat35 = new ItemStack(Items.PAPER, 1);
        NBTTagCompound pat35Tag = new NBTTagCompound();
        pat35Tag.setString("Encoded", "slot35");
        pat35.setTagCompound(pat35Tag);
        provTile.patternInventory().setStackInSlot(0, pat0);
        provTile.patternInventory().setStackInSlot(35, pat35);
        assertTrue(provTile.patternInventory().isItemValid(0, new ItemStack(new FakePatternItem(), 1)));
        MEPatternProviderBehavior provBehavior = provTile.behavior(MEPatternProviderBehavior.class);
        assertTrue(provBehavior.setMode(PatternBlockingStateMachine.Mode.ISOLATED));
        provBehavior.table().singleItems().setStackInSlot(0, new ItemStack(Items.REDSTONE, 16));
        provBehavior.table().pushItem(0, new ItemStack(Items.GOLD_INGOT, 32));
        provBehavior.table().pushFluid(0, new FluidStack(WATER, 1500));
        world.setTileEntity(pos, provTile);

        NonNullList<ItemStack> provDrops = NonNullList.create();
        provBlock.getDrops(provDrops, world, pos, provBlock.getDefaultState(), 0);
        provBlock.breakBlock(world, pos, provBlock.getDefaultState());
        assertTrue("ME pattern provider must not dump patterns or items on break", world.spawned.isEmpty());
        assertEquals(1, provDrops.size());
        assertTrue(provDrops.get(0).hasTagCompound());
        assertTrue(provDrops.get(0).getTagCompound().hasKey(BlockHatch.DROP_NBT_KEY, 10));

        PatternProviderTile restoredProv = new PatternProviderTile(provSpec);
        world.setTileEntity(pos, restoredProv);
        provBlock.onBlockPlacedBy(world, pos, provBlock.getDefaultState(), null, provDrops.get(0));
        assertSame(
                Items.PAPER, restoredProv.patternInventory().getStackInSlot(0).getItem());
        assertEquals(
                "slot0",
                restoredProv
                        .patternInventory()
                        .getStackInSlot(0)
                        .getTagCompound()
                        .getString("Encoded"));
        assertSame(
                Items.PAPER, restoredProv.patternInventory().getStackInSlot(35).getItem());
        assertEquals(
                "slot35",
                restoredProv
                        .patternInventory()
                        .getStackInSlot(35)
                        .getTagCompound()
                        .getString("Encoded"));
        MEPatternProviderBehavior restoredBehavior = restoredProv.behavior(MEPatternProviderBehavior.class);
        assertEquals(
                PatternBlockingStateMachine.Mode.ISOLATED,
                restoredBehavior.state().mode());
        assertEquals(16, restoredBehavior.table().singleItems().getSlotDirect(0).getCount());
        assertEquals(
                32,
                restoredBehavior.table().get(0).itemStorage().getSlotDirect(0).getCount());
        assertEquals(1500, restoredBehavior.table().get(0).fluidStorage().getTankDirect(0).amount);

        HatchSpec normalItemSpec = hatches.getById("mmceu:item_input_normal");
        BlockHatch normalBlock = new BlockHatch(normalItemSpec);
        TileHatchStatic normalTile = new TileHatchStatic(normalItemSpec);
        normalTile.findStorageHandler(FlatItemStorage.class).setStackInSlot(0, new ItemStack(Items.COAL, 10));
        world.setTileEntity(pos, normalTile);
        normalBlock.breakBlock(world, pos, normalBlock.getDefaultState());
        assertEquals(1, world.spawned.size());
        assertEquals(10, world.spawned.get(0).getCount());
    }

    @Test
    public void concurrentFluidAndGasOutputRoutesAcrossHybridHatchesWithoutCommitException() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        BuiltinResources.registerAll(types);
        HatchRegistry hatches = new HatchRegistry();
        BuiltinHatches.registerAll(hatches);
        CompatPluginManager plugins = new CompatPluginManager("mekanism"::equals).registerDefaults();
        plugins.load(types, hatches);
        assertTrue(plugins.failures().toString(), plugins.failures().isEmpty());

        HatchSpec outSpec = hatches.getById("mmceu:fluid_output_normal");
        TileHatchStatic h1 = new TileHatchStatic(outSpec);
        TileHatchStatic h2 = new TileHatchStatic(outSpec);

        RecipeDefinitionIR ir = new RecipeDefinitionIR(
                "test",
                "mmceu:hybrid_dual_out",
                "mmceu:test_machine",
                10,
                0,
                true,
                1,
                0,
                Integer.MAX_VALUE,
                Integer.MAX_VALUE,
                ~0,
                Arrays.asList(
                        new RecipeRequirement<>(
                                BuiltinResources.FLUID,
                                HatchRole.OUTPUT,
                                new FluidRequirementStack(WATER, null, 500),
                                false,
                                1f,
                                "",
                                false,
                                false),
                        new RecipeRequirement<>(
                                MekanismCompatPlugin.GAS,
                                HatchRole.OUTPUT,
                                new GasRequirementStack(testGas, 400),
                                false,
                                1f,
                                "",
                                false,
                                false)),
                Collections.emptyList(),
                Collections.emptyList(),
                false,
                false,
                "",
                com.shiver.mmceu.api.recipe.RecipeCallbacks.EMPTY,
                true,
                "",
                Collections.emptyList(),
                com.shiver.mmceu.api.recipe.RecipeCommandContainer.EMPTY,
                Collections.emptyMap(),
                Collections.emptyList());
        CompiledRecipe compiled = ir.compile(types);
        ParallelRecipeSolver solver = new ParallelRecipeSolver();

        RecipeInventory twoInv = new RecipeInventory.Builder(types)
                .add(BuiltinResources.FLUID, HatchRole.OUTPUT, "", 0, h1.findStorageHandler(FlatFluidStorage.class))
                .add(BuiltinResources.FLUID, HatchRole.OUTPUT, "", 0, h2.findStorageHandler(FlatFluidStorage.class))
                .add(MekanismCompatPlugin.GAS, HatchRole.OUTPUT, "", 0, h1.findStorageHandler(FlatGasStorage.class))
                .add(MekanismCompatPlugin.GAS, HatchRole.OUTPUT, "", 0, h2.findStorageHandler(FlatGasStorage.class))
                .build();
        RecipeQuery twoQuery = new RecipeQuery(
                twoInv, 0, 0, new ModifierLedger(types.size(), () -> {}).resolved(), 1, false, ConditionContext.EMPTY);
        ParallelRecipeSolver.Match twoMatch = solver.solve(compiled, twoQuery);
        assertNotNull(twoMatch);
        RecipeExecution twoExec = twoMatch.execution();
        assertTrue(twoExec.start());
        assertTrue(twoExec.finish(twoInv));
        assertEquals(500, h1.findStorageHandler(FlatFluidStorage.class).getTankDirect(0).amount);
        assertEquals(0L, h1.findStorageHandler(FlatGasStorage.class).amount());
        assertTrue(h2.findStorageHandler(FlatFluidStorage.class).isEmpty());
        assertEquals(400L, h2.findStorageHandler(FlatGasStorage.class).stored(testGas));

        TileHatchStatic single = new TileHatchStatic(outSpec);
        RecipeInventory oneInv = new RecipeInventory.Builder(types)
                .add(BuiltinResources.FLUID, HatchRole.OUTPUT, "", 0, single.findStorageHandler(FlatFluidStorage.class))
                .add(MekanismCompatPlugin.GAS, HatchRole.OUTPUT, "", 0, single.findStorageHandler(FlatGasStorage.class))
                .build();
        RecipeQuery oneQuery = new RecipeQuery(
                oneInv, 0, 0, new ModifierLedger(types.size(), () -> {}).resolved(), 1, false, ConditionContext.EMPTY);
        ParallelRecipeSolver.Match oneMatch = solver.solve(compiled, oneQuery);
        assertNotNull(oneMatch);
        RecipeExecution oneExec = oneMatch.execution();
        assertFalse("Single hybrid hatch cannot simultaneously output fluid and gas", oneExec.start());
        assertTrue(single.findStorageHandler(FlatFluidStorage.class).isEmpty());
        assertEquals(0L, single.findStorageHandler(FlatGasStorage.class).amount());

        single.findStorageHandler(FlatGasStorage.class).fill(testGas, 100, true);
        NBTTagCompound fluidTag = new NBTTagCompound();
        FlatFluidStorage srcFluid = new FlatFluidStorage(1, 1000, true);
        srcFluid.fill(new FluidStack(WATER, 200), true);
        StorageBehaviors.FLUIDS.write(srcFluid, fluidTag);
        StorageBehaviors.FLUIDS.read(single.findStorageHandler(FlatFluidStorage.class), fluidTag);
        assertTrue(single.findStorageHandler(FlatFluidStorage.class).isEmpty());
        assertEquals(100L, single.findStorageHandler(FlatGasStorage.class).amount());
    }

    @Test
    public void globalOriginalConfigsRoundTripAndDriveMachineAndRecipeDefaults() throws Exception {
        MMCEUConfig previous = MMCEUConfig.current;
        try {
            File cfgFile = new File(folder.newFolder("global_cfg"), "mmceu.cfg");
            MMCEUConfig cfg = new MMCEUConfig(cfgFile);
            assertFalse(cfg.server.enableDurationMultiplier);
            assertFalse(cfg.general.onlyOneMachineController);
            assertTrue(cfg.general.enableFluxNetworksIntegration);
            assertTrue(cfg.parallel.machineParallelizeEnabledByDefault);
            assertTrue(cfg.parallel.recipeParallelizeEnabledByDefault);
            assertEquals(2048, cfg.parallel.maxMachineParallelism);
            assertFalse(cfg.factory.enableFactoryControllerByDefault);
            assertEquals(10, cfg.factory.defaultFactoryMaxThread);

            cfg.server.enableDurationMultiplier = true;
            cfg.general.onlyOneMachineController = true;
            cfg.general.enableFluxNetworksIntegration = false;
            cfg.parallel.machineParallelizeEnabledByDefault = false;
            cfg.parallel.recipeParallelizeEnabledByDefault = false;
            cfg.parallel.maxMachineParallelism = 777;
            cfg.factory.enableFactoryControllerByDefault = true;
            cfg.factory.defaultFactoryMaxThread = 14;
            cfg.client.generalCasingColor = 0x112233;
            cfg.save();

            MMCEUConfig reloaded = new MMCEUConfig(cfgFile);
            assertTrue(reloaded.server.enableDurationMultiplier);
            assertTrue(reloaded.general.onlyOneMachineController);
            assertFalse(reloaded.general.enableFluxNetworksIntegration);
            assertFalse(reloaded.parallel.machineParallelizeEnabledByDefault);
            assertFalse(reloaded.parallel.recipeParallelizeEnabledByDefault);
            assertEquals(777, reloaded.parallel.maxMachineParallelism);
            assertTrue(reloaded.factory.enableFactoryControllerByDefault);
            assertEquals(14, reloaded.factory.defaultFactoryMaxThread);
            assertEquals(0x112233, reloaded.client.generalCasingColor);

            MMCEUConfig.current = reloaded;
            Path machineryDir = folder.newFolder("machinery").toPath();
            Files.write(
                    machineryDir.resolve("cfg_machine.json"),
                    """
                    {
                      "registryname": "cfg_machine",
                      "localizedname": "Config Machine",
                      "parts": [
                        {"x": 1, "y": 0, "z": 0, "elements": "minecraft:stone"}
                      ]
                    }
                    """
                            .getBytes(StandardCharsets.UTF_8));
            ResourceTypeRegistry types = new ResourceTypeRegistry();
            BuiltinResources.registerAll(types);
            DefinitionIRBundle bundle = new ParallelJsonDefinitionLoader(types, 1).loadMachinery(machineryDir);
            assertTrue(bundle.report.diagnostics.toString(), bundle.report.valid());
            var ir = bundle.machines.get(0);
            assertEquals(0x112233, ir.meta.color);
            assertTrue(ir.meta.hasFactory);
            assertEquals(14, ir.meta.maxExecutionSlots);
            assertFalse(ir.behavior.parallelizable);
            assertEquals(777, ir.behavior.maxParallelism);

            assertTrue(ModContent.discoverDedicatedControllers(machineryDir).isEmpty());
            assertTrue(ModContent.registerDedicatedController(
                            new ResourceLocation("mmceu", "suppressed_ctrl"), "Suppressed", 0x112233, true, false)
                    .isEmpty());

            reloaded.general.onlyOneMachineController = false;
            List<BlockController> scanned = ModContent.scanDedicatedControllers(machineryDir);
            assertEquals(2, scanned.size());
            assertEquals(0x112233, scanned.get(0).defaultColor());

            assertFalse(RecipeBuilder.newBuilder("cfg_recipe", "mmceu:cfg_machine", 20)
                    .definition()
                    .parallelized);

            MachineBuilder.registerMachine("mmceu:ct_cfg_machine", "CT Config Machine");
            MachineBuilder ctBuilder = MachineBuilder.getBuilder("mmceu:ct_cfg_machine");
            ctBuilder.getBlockArrayBuilder().addBlock(1, 0, 0, "minecraft:stone");
            var ctIr = ctBuilder.definition();
            assertEquals(0x112233, ctIr.meta.color);
            assertTrue(ctIr.meta.hasFactory);
            assertEquals(14, ctIr.meta.maxExecutionSlots);
            assertFalse(ctIr.behavior.parallelizable);
            assertEquals(777, ctIr.behavior.maxParallelism);
        } finally {
            MMCEUConfig.current = previous;
        }
    }

    @Test
    public void orphanSmartStringAssetsAndDeadLangEntriesAreRemoved() throws Exception {
        Path assets = Paths.get("src/main/resources/assets/mmceu");
        assertFalse(Files.exists(assets.resolve("models/block/blocksmartinterface_string.json")));
        assertFalse(Files.exists(assets.resolve("models/item/blocksmartinterface_string.json")));
        String bs = new String(
                Files.readAllBytes(assets.resolve("blockstates/blocksmartinterface.json")), StandardCharsets.UTF_8);
        assertFalse(bs.contains("type=string"));

        for (String langFile : new String[] {"en_US.lang", "zh_CN.lang"}) {
            String text =
                    new String(Files.readAllBytes(assets.resolve("lang").resolve(langFile)), StandardCharsets.UTF_8);
            assertTrue(langFile, text.contains("tile.mmceu.crushing_wheels.name="));
            assertFalse(langFile, text.contains("block.mmceu.crushing_wheels.name="));
            assertFalse(langFile, text.contains("tile.mmceu.blockinputbus.tiny.name="));
            assertFalse(langFile, text.contains("tile.mmceu.machinecontroller.deprecated.tip.0="));
            assertFalse(langFile, text.contains("mmceu.condition.dimension="));
            assertFalse(langFile, text.contains("gui.hatch.filter_tooltip="));
            assertFalse(langFile, text.contains("gui.hatch.search_placeholder="));
            assertTrue(langFile, text.contains("tile.mmceu.blockcasing.plain.name="));
            assertTrue(langFile, text.contains("tile.mmceu.blockcontroller.name="));
            assertTrue(langFile, text.contains("tile.mmceu.blockfactorycontroller.name="));
            assertTrue(langFile, text.contains("tile.mmceu.blockparallelcontroller.tip="));
            assertTrue(langFile, text.contains("tile.mmceu.blockupgradebus.tip="));
        }
    }
}
