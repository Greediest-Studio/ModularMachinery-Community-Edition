package com.shiver.mmceu.recipe.loader;

import static org.junit.Assert.*;

import com.google.gson.JsonParser;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.recipe.CompiledRecipe;
import com.shiver.mmceu.api.recipe.SmartInterfaceRequirement;
import com.shiver.mmceu.api.structure.*;
import com.shiver.mmceu.assembly.AssemblyPlan;
import com.shiver.mmceu.assembly.StructureMaterialAggregator;
import com.shiver.mmceu.client.preview.data.PreviewPattern;
import com.shiver.mmceu.client.preview.data.PreviewStructureBuilder;
import com.shiver.mmceu.client.preview.data.PreviewUpgrade;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.core.block.TileCasing;
import com.shiver.mmceu.core.item.ConstructSelection;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.TileHatchStatic;
import com.shiver.mmceu.hatch.behavior.SmartInterfaceBehavior;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.HatchBusIndex;
import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.CompiledRecipeDriver;
import com.shiver.mmceu.recipe.RecipeInventory;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.HorizontalRotation;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec.SmartInfo;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.validation.IncrementalStructureValidator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class MachineStructureParityTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static MachineDefinition parse(String fields) {
        String json = "{'registryname':'press'," + fields + "}";
        MachineDefinitionIR ir = new MachineJsonParser(new ResourceTypeRegistry())
                .parse("press.json", new JsonField("$", new JsonParser().parse(json.replace('\'', '"'))));
        return new MachineDefinition(ir.meta, ir.blueprint, ir.behavior, ir.visual);
    }

    @Test
    public void overlaysReplaceSlotsAndKeepPreviewIndependentOfMatching() {
        MachineDefinition machine = parse("'hide-components-when-formed':false,'hide-structure':true,"
                + "'controller-bounding-box':[-0.25,0,0.125,2.5,1,3],"
                + "'parts':[{'x':{'min':-20,'max':20},'y':[-1,0,1],'z':[0,1],'elements':'minecraft:stone'},"
                + "{'x':[1,2],'elements':'minecraft:glass','selector-tag':'obsolete'},"
                + "{'x':1,'elements':'minecraft:dirt','selector-tag':'new','nbt':{'tier':1},'preview-nbt':{'tier':2}},"
                + "{'x':2,'elements':'minecraft:air'}]");
        CompiledStructure c = machine.compiled.get(EnumFacing.NORTH);
        assertEquals(41 * 3 * 2 - 1, c.totalBlockCount);
        assertNull(c.matcherAt(0, 0, 0));
        assertEquals(1, c.functionalSlots.size());
        assertEquals("new", c.functionalSlots.at(1, 0, 0).selectorTag);
        assertNull(c.functionalSlots.at(2, 0, 0));
        assertNull(c.matcherAt(2, 0, 0).match(Blocks.AIR.getDefaultState(), null));
        BlockMatcher matcher = c.matcherAt(1, 0, 0);
        assertEquals(2, matcher.previewNbt().getInteger("tier"));
        assertEquals(1, matcher.placementNbt().getInteger("tier"));
        assertNull(matcher.match(Blocks.DIRT.getDefaultState(), matcher.placementNbt()));
        assertEquals(MatchFailure.WRONG_NBT, matcher.match(Blocks.DIRT.getDefaultState(), matcher.previewNbt()));
        assertEquals(new AxisAlignedBB(-0.25, 0, 0.125, 2.5, 1, 3), machine.visual.controllerBounds);
        assertFalse(machine.visual.hideStructure);
        String core = "'parts':[{'x':1,'elements':'minecraft:stone'}]";
        assertTrue(parse("'hide-structure':true," + core).visual.hideStructure);
        assertTrue(parse("'hide-components-when-formed':true," + core).visual.hideStructure);
        assertThrows(JsonField.Invalid.class, () -> parse("'controller-bounding-box':[1,2]," + core));
    }

    @Test
    public void exportedDirectionalMetadataRoundTripsThroughTheMachineCompiler() {
        BlockController block = new BlockController(false);
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            BlockHatch hatch = new BlockHatch(f.hatches[0].spec());
            for (EnumFacing facing : EnumFacing.Plane.HORIZONTAL) {
                HorizontalRotation rotation = HorizontalRotation.of(facing);
                IBlockState[] states = {
                    block.getDefaultState().withProperty(BlockController.FACING, facing),
                    Blocks.FURNACE.getStateFromMeta(4),
                    Blocks.OAK_STAIRS.getStateFromMeta(0),
                    Blocks.OAK_STAIRS.getStateFromMeta(7),
                    Blocks.PISTON.getStateFromMeta(5),
                    Blocks.LOG.getStateFromMeta(4),
                    Blocks.LOG.getStateFromMeta(8)
                };
                ConstructSelection.ExportResult exported = ConstructSelection.export(
                        (x, y, z) -> states[x - 10],
                        new BlockPos(10, 64, 20),
                        new BlockPos(9 + states.length, 64, 20),
                        "rotated",
                        "Rotated");
                assertEquals(facing, exported.controllerFacing);
                assertEquals(states.length - 1, exported.blockCount);
                MachineDefinitionIR ir = new MachineJsonParser(f.types)
                        .parse("rotated.json", new JsonField("$", new JsonParser().parse(exported.json)));
                MachineDefinition def = new MachineDefinition(ir.meta, ir.blueprint, ir.behavior, ir.visual);
                CompiledStructure compiled = def.compiled.get(facing);
                for (int x = 1; x < states.length; x++) {
                    BlockMatcher matcher = compiled.matcherAt(x, 0, 0);
                    assertNotNull(facing + " x=" + x, matcher);
                    assertSame(facing + " x=" + x, states[x], matcher.representativeState());
                    assertEquals(1, matcher.variants().size());
                    assertNull(matcher.match(states[x], null));
                }
                IBlockState local = hatch.getDefaultState()
                        .withProperty(BlockHatch.FACING, facing)
                        .withRotation(rotation.inverse().rotation);
                assertEquals(EnumFacing.NORTH, local.getValue(BlockHatch.FACING));
                assertEquals(
                        facing,
                        hatch.getStateFromMeta(hatch.getMetaFromState(local))
                                .withRotation(rotation.rotation)
                                .getValue(BlockHatch.FACING));
            }
        }
    }

    @Test
    public void previewShowsOnlySelectedJsonUpgradesAndDeduplicatesLegacySlots() {
        MachineDefinition def = parse("'parts':[{'x':1,'elements':'minecraft:stone'},"
                + "{'x':2,'kind':'MODIFIER','elements':'minecraft:iron_block','target':'duration','value':0.5}],"
                + "'modifiers':[{'x':1,'description':'lens','elements':'minecraft:glass','target':'duration','value':0.5},"
                + "{'x':3,'description':'extra','elements':'minecraft:gold_block','target':'duration','value':0.8}],"
                + "'dynamic-patterns':[{'name':'arm','start':[4,0,0],'faces':['north','south'],'minSize':1,'maxSize':3,"
                + "'parts':[{'elements':'minecraft:stone'}],'modifiers':[{'y':1,'elements':'minecraft:dirt',"
                + "'description':'slice','target':'duration','value':0.5}]}]");
        for (int length : new int[] {1, 2, 3}) {
            PreviewStructureBuilder.BuildResult preview = PreviewStructureBuilder.build(
                    new PreviewStructureBuilder.BuildRequest(def, length, false, 0, 4, EnumFacing.EAST),
                    new java.util.concurrent.atomic.AtomicInteger(4));
            Map<BlockPos, PreviewUpgrade> upgrades = new HashMap<>();
            for (PreviewUpgrade upgrade : preview.getUpgrades()) {
                assertNull(upgrades.put(upgrade.position, upgrade));
            }
            assertEquals(3 + length, upgrades.size());
            assertEquals(
                    "lens", upgrades.get(new BlockPos(0, 0, 1)).description().get(0));
            assertEquals(
                    "extra", upgrades.get(new BlockPos(0, 0, 3)).description().get(0));
            assertTrue(upgrades.containsKey(new BlockPos(0, 0, 2)));
            for (int r = 0; r < length; r++) {
                assertEquals(
                        "slice",
                        upgrades.get(new BlockPos(r, 1, 4)).description().get(0));
            }
            assertEquals(2 + length, new AssemblyPlan(def.compiled.get(EnumFacing.EAST), length).size());
        }
    }

    private static final class World implements StructureAccess {
        final Map<BlockPos, IBlockState> cells = new HashMap<>();
        final Map<BlockPos, Object> tiles = new HashMap<>();
        int reads, tilesRead, nbtReads;
        int missing = Integer.MIN_VALUE;
        NBTTagCompound nbt;

        void put(int x, int y, int z, Block block) {
            cells.put(new BlockPos(x, y, z), block.getDefaultState());
        }

        public boolean isChunkLoaded(int x, int z) {
            return x != missing;
        }

        public IBlockState getBlockState(int x, int y, int z) {
            assertNotEquals("read in unloaded column", missing, x >> 4);
            reads++;
            return cells.getOrDefault(new BlockPos(x, y, z), Blocks.AIR.getDefaultState());
        }

        public void setComponentState(int x, int y, int z, IBlockState state) {
            cells.put(new BlockPos(x, y, z), state);
        }

        public NBTTagCompound getTileNbt(int x, int y, int z) {
            nbtReads++;
            return nbt;
        }

        public Object getTileEntity(int x, int y, int z) {
            tilesRead++;
            return tiles.get(new BlockPos(x, y, z));
        }
    }

    private static RegistryHolder registry(ControllerFixture f, String... definitions) {
        DefinitionIRBundle.Builder bundle = new DefinitionIRBundle.Builder();
        for (String json : definitions) {
            bundle.add(new MachineJsonParser(f.types)
                    .parse("test.json", new JsonField("$", new JsonParser().parse(json.replace('\'', '"')))));
        }
        RegistryHolder holder = new RegistryHolder();
        holder.swap(new RegistrySnapshotCompiler(f.types, new AdapterRegistry(), 1).compile(bundle.build()));
        return holder;
    }

    private static TileController generic(boolean factory, EnumFacing facing) {
        BlockController block = new BlockController(factory);
        return block.createTileEntity(null, block.getDefaultState().withProperty(BlockController.FACING, facing));
    }

    private static ItemStack blueprint(String id) {
        ItemStack stack = new ItemStack(Items.PAPER);
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setString("dynamicmachine", "mmceu:" + id);
        stack.setTagCompound(nbt);
        return stack;
    }

    @Test
    public void ordinaryAndFactoryControllersRematchOnlyAfterBreakingAndRespectBlueprints() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            RegistryHolder holder = registry(
                    f,
                    "{'registryname':'exclusive','factory-only':true,'parts':[{'x':1,'elements':'minecraft:glass'}]}",
                    "{'registryname':'manual','requires-blueprint':true,'parts':[{'x':1,'elements':'minecraft:glass'}]}",
                    "{'registryname':'shared','has-factory':true,'parts':[{'x':1,'elements':'minecraft:dirt'}]}",
                    "{'registryname':'basic','parts':[{'x':1,'elements':'minecraft:stone'}]}");
            World world = new World();
            world.put(0, 0, 1, Blocks.GLASS);
            TileController tile = generic(false, EnumFacing.EAST);
            tile.attach(f.scheduler, f.index, world, holder);
            assertEquals(2, f.validator.tick(world));
            assertNull(tile.structure());
            for (int i = 0; i < 39; i++) {
                assertEquals(0, f.validator.tick(world));
            }
            assertEquals(2, f.validator.tick(world));
            assertEquals(4, world.reads);
            world.put(0, 0, 1, Blocks.STONE);
            f.validator.onBlockChanged(world, 0, 0, 1);
            f.validator.tick(world);
            assertEquals("basic", tile.machineId().getPath());
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            assertEquals(0, f.index.pendingCount());
            world.reads = 0;
            for (int i = 0; i < 1000; i++) {
                assertEquals(0, f.validator.tick(world));
            }
            assertEquals(0, world.reads);

            world.put(0, 0, 1, Blocks.DIRT);
            f.validator.onBlockChanged(world, 0, 0, 1);
            assertNull(tile.structure());
            assertEquals(0, f.index.size());
            f.validator.tick(world);
            assertEquals("shared", tile.machineId().getPath());
            tile.setBlueprintStack(blueprint("shared"));
            world.put(0, 0, 1, Blocks.STONE);
            f.validator.onBlockChanged(world, 0, 0, 1);
            assertEquals("shared", tile.machineId().getPath());
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            tile.setBlueprintStack(blueprint("manual"));
            f.validator.tick(world);
            assertEquals("manual", tile.machineId().getPath());
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(0, 0, 1, Blocks.GLASS);
            f.validator.onBlockChanged(world, 0, 0, 1);
            f.validator.tick(world);
            assertTrue(tile.canRun());
            tile.setBlueprintStack(ItemStack.EMPTY);
            f.validator.tick(world);
            assertNull(tile.structure());
            tile.detach();
            assertEquals(0, f.index.pendingCount());

            TileController factory = generic(true, EnumFacing.EAST);
            factory.attach(f.scheduler, f.index, world, holder);
            f.validator.tick(world);
            assertEquals("exclusive", factory.machineId().getPath());
            assertTrue(factory.canRun());
            NBTTagCompound saved = factory.writeToNBT(new NBTTagCompound());
            factory.detach();
            world.put(0, 0, 1, Blocks.STONE);
            TileController restored = generic(true, EnumFacing.EAST);
            restored.readFromNBT(saved);
            restored.attach(f.scheduler, f.index, world, holder);
            f.validator.tick(world);
            assertNull(restored.structure());
            world.put(0, 0, 1, Blocks.DIRT);
            restored.requestAutoForm();
            f.validator.tick(world);
            assertEquals("shared", restored.machineId().getPath());
            restored.detach();
            world.put(0, 0, 1, Blocks.GLASS);
            restored.attach(f.scheduler, f.index, world, holder);
            f.validator.tick(world);
            assertEquals("exclusive", restored.machineId().getPath());
            restored.detach();
        }
    }

    @Test
    public void genericBreakRemembersTheFailedCellPerCandidateAndRescansAfterRepair() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            RegistryHolder holder = registry(
                    f,
                    "{'registryname':'line','parts':[{'x':[1,2,3,17],'elements':'minecraft:stone'}]}",
                    "{'registryname':'other','parts':[{'x':1,'elements':'minecraft:glass'}]}");
            World world = new World();
            for (int x : new int[] {1, 2, 3, 17}) world.put(x, 0, 0, Blocks.STONE);
            TileController tile = generic(false, EnumFacing.NORTH);
            tile.attach(f.scheduler, f.index, world, holder);
            f.validator.tick(world);
            assertEquals("line", tile.machineId().getPath());
            world.put(17, 0, 0, Blocks.AIR);
            f.validator.onBlockChanged(world, 17, 0, 0);
            assertNull(tile.structure());
            world.reads = 0;
            assertEquals(2, f.validator.tick(world));
            assertEquals(2, world.reads);
            world.missing = 1;
            f.validator.onChunkUnload(1, 0);
            assertEquals(2, f.validator.tick(world));
            assertEquals(3, world.reads);
            world.missing = -99;
            world.put(17, 0, 0, Blocks.STONE);
            world.put(3, 0, 0, Blocks.AIR);
            f.validator.onChunkLoad(world, 1, 0);
            assertEquals(5, f.validator.tick(world));
            assertNull(tile.structure());
            for (int i = 1; i < 40; i++) assertEquals(0, f.validator.tick(world));
            assertEquals(2, f.validator.tick(world));
            world.put(1, 0, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 1, 0, 0);
            f.validator.tick(world);
            assertEquals("other", tile.machineId().getPath());
            tile.detach();
            assertEquals(0, f.index.pendingCount());
        }
    }

    @Test
    public void autoFormUsesNearestNonAirAnchorAndSharesOneCellBudgetAcrossFrames() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            RegistryHolder holder = registry(
                    f,
                    "{'registryname':'column','parts':[{'x':1,'elements':'minecraft:air'},"
                            + "{'x':[17,2],'elements':'minecraft:stone'}]}");
            for (HorizontalRotation rotation : HorizontalRotation.values()) {
                assertEquals(
                        rotation.toWorld(BlockPos.ORIGIN, 2, 0, 0),
                        holder.current()
                                .autoForm
                                .candidates(rotation.facing, false)
                                .get(0)
                                .offset);
            }
            IncrementalStructureValidator validator = new IncrementalStructureValidator(f.index, 1);
            World world = new World();
            TileController tile = generic(false, EnumFacing.NORTH);
            tile.attach(f.scheduler, f.index, world, holder);
            assertEquals(1, validator.tick(world));
            assertEquals(1, world.reads);
            world.put(2, 0, 0, Blocks.STONE);
            world.put(17, 0, 0, Blocks.STONE);
            world.missing = 1;
            validator.onBlockChanged(world, 2, 0, 0);
            for (int i = 0; i < 4; i++) {
                assertEquals(1, validator.tick(world));
            }
            assertNull(tile.structure());
            world.missing = -99;
            validator.onChunkLoad(world, 1, 0);
            for (int i = 0; i < 4; i++) {
                assertEquals(1, validator.tick(world));
            }
            assertTrue(tile.canRun());
            assertEquals(0, f.index.pendingCount());
            tile.detach();
        }
    }

    @Test
    public void smartInterfacesKeepPlayerValuesAndStartTheMatchingRecipeOnFormation() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            HatchRegistry registry = new HatchRegistry();
            BuiltinHatches.registerAll(registry);
            var spec = registry.getById("smart_interface");
            var layout = StructureBlueprint.builder();
            World world = new World();
            SmartInterfaceBehavior[] ports = new SmartInterfaceBehavior[6];
            for (int i = 0; i < ports.length; i++) {
                int x = i + 1;
                var hatch = new TileHatchStatic(spec);
                hatch.setPos(new BlockPos(x, 0, 0));
                ports[i] = hatch.behavior(SmartInterfaceBehavior.class);
                layout.slot(x, 0, 0, BlockMatcher.wildcard(Blocks.STONE), FunctionalSlotKind.HATCH);
                world.put(x, 0, 0, Blocks.STONE);
                world.tiles.put(hatch.getPos(), hatch);
            }
            ports[1].set("old_machine", 99);
            ports[4].set("speed", 37);
            Map<String, SmartInfo> info = new LinkedHashMap<>();
            info.put("pressure", new SmartInfo("", "", "", 8, -1));
            info.put("speed", new SmartInfo("", "", "", 5, 20));
            info.put("heat", new SmartInfo("", "", "", 3.5F, 10));
            info.put("flow", new SmartInfo("", "", "", 7, 10));
            var behavior = new MachineBehaviorSpec(
                    true,
                    1,
                    1,
                    MachineBehaviorSpec.FailurePolicy.STILL,
                    List.of("legacy"),
                    false,
                    false,
                    Map.of(),
                    info);
            assertEquals(0, new SmartInfo("", "", "", 4).priority);
            var definition = new MachineDefinition(f.definition.meta, layout.build(), behavior, f.definition.visual);
            var recipe = new CompiledRecipe.Builder(definition.meta.id, new ResourceLocation("mmceu:smart_gate"))
                    .duration(40)
                    .controls(
                            Map.of(),
                            List.of(
                                    new SmartInterfaceRequirement("speed", 37, 37),
                                    new SmartInterfaceRequirement("heat", 3.5F, 3.5F),
                                    new SmartInterfaceRequirement("legacy", 0, 0),
                                    new SmartInterfaceRequirement("pressure", 8, 8),
                                    new SmartInterfaceRequirement("flow", 7, 7)))
                    .build(f.types::ordinalOf);
            var driver =
                    new CompiledRecipeDriver(new CompiledRecipeBook(f.types, definition.meta.id, List.of(recipe))) {
                        int changes;

                        @Override
                        public void controlsChanged(TileController tile) {
                            changes++;
                            for (SmartInterfaceBehavior smart : tile.hatches().smartInterfaces()) {
                                assertTrue(behavior.smartInterfacePresets.contains(smart.typeKey()));
                            }
                        }
                    };
            var tile = new TileController(definition, EnumFacing.NORTH, f.types, driver);
            tile.attach(f.scheduler, f.index, world);
            f.validator.tick(world);
            assertTrue(tile.canRun());
            assertEquals(
                    List.of("heat", "flow", "legacy", "pressure", "speed", "speed"),
                    java.util.Arrays.stream(ports)
                            .map(SmartInterfaceBehavior::typeKey)
                            .toList());
            assertEquals(37F, ports[4].value(), 0F);
            assertEquals(5F, ports[5].value(), 0F);
            assertEquals(1, driver.changes);
            f.scheduler.tick(1);
            f.scheduler.awaitIdle();
            f.scheduler.tick(2);
            assertEquals(40, tile.slots().get(0).durationTicks());
            var replacement = new TileHatchStatic(spec);
            replacement.setPos(new BlockPos(1, 0, 0));
            world.tiles.put(replacement.getPos(), replacement);
            f.validator.onBlockChanged(world, 1, 0, 0);
            var smart = replacement.behavior(SmartInterfaceBehavior.class);
            assertEquals(2, driver.changes);
            assertEquals("heat", smart.typeKey());
            assertEquals(3.5F, smart.value(), 0F);
            assertEquals(37F, ports[4].value(), 0F);
            tile.detach();
        }
    }

    @Test
    public void revisionChecksUseHandlerIdentityEvenWithDynamicSelectors() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            class Energy extends net.minecraftforge.energy.EnergyStorage
                    implements com.shiver.mmceu.api.resource.ResourceHandler {
                int reads;

                Energy() {
                    super(1000);
                }

                @Override
                public long getRevision() {
                    reads++;
                    return 1;
                }

                @Override
                public int hashCode() {
                    return 0;
                }

                @Override
                public boolean equals(Object o) {
                    return o instanceof Energy;
                }
            }
            Energy a = new Energy(), b = new Energy();
            RecipeInventory inventory = new RecipeInventory.Builder(f.types)
                    .add(BuiltinResources.ENERGY, HatchRole.INPUT, "power", 0, a)
                    .add(BuiltinResources.ENERGY, HatchRole.INPUT, "power_arm_0", 0, a)
                    .add(BuiltinResources.ENERGY, HatchRole.INPUT, "power_arm_1", 0, b)
                    .build();
            long version = inventory.refresh();
            a.reads = b.reads = 0;
            assertEquals(version, inventory.refresh());
            assertEquals(1, a.reads);
            assertEquals(1, b.reads);
        }
    }

    @Test
    public void jsonReplacementsPreserveHatchesAndChangeActiveDurationAndEnergyLocally() throws Exception {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            RegistryHolder holder = registry(
                    f,
                    "{'registryname':'press','parts':["
                            + "{'x':1,'elements':'minecraft:stone','tag':'feed'},"
                            + "{'x':{'min':2,'max':15},'elements':'minecraft:stone'}],"
                            + "'modifiers':[{'x':1,'elements':'minecraft:glass','description':'lens',"
                            + "'modifier':{'target':'duration','multiplier':0.5}},"
                            + "{'x':20,'elements':'minecraft:dirt','description':'boost','modifier':["
                            + "{'target':'duration','multiplier':0.5},{'target':'energy','multiplier':0.25}]}]}");
            MachineDefinition def = holder.current().machines.get(new ResourceLocation("mmceu:press"));
            World world = new World();
            for (int i = 1; i <= 15; i++) {
                world.put(0, 0, -i, Blocks.STONE);
            }
            world.tiles.put(new BlockPos(0, 0, -1), f.hatches[0]);
            CompiledRecipe recipe = new CompiledRecipe.Builder(def.meta.id, new ResourceLocation("mmceu:timed"))
                    .duration(40)
                    .build(f.types::ordinalOf);
            CompiledRecipeDriver driver = new CompiledRecipeDriver(
                    new CompiledRecipeBook(f.types, def.meta.id, java.util.Collections.singletonList(recipe)));
            TileController tile = new TileController(def, EnumFacing.WEST, f.types, driver);
            tile.attach(f.scheduler, f.index, world);
            f.validator.tick(world);
            assertTrue(tile.canRun());
            assertTrue(tile.structure().foundModifiers().isEmpty());
            assertEquals(
                    FunctionalSlotKind.HATCH,
                    tile.structure().compiledStructure().functionalSlots.at(0, 0, -1).kind);
            for (int i = 1; i <= 2; i++) {
                f.scheduler.tick(i);
                f.scheduler.awaitIdle();
            }
            assertEquals(40, tile.slots().get(0).durationTicks());
            long version = tile.modifierVersion();
            world.reads = 0;
            world.put(0, 0, -20, Blocks.DIRT);
            f.validator.onBlockChanged(world, 0, 0, -20);
            assertEquals(1, world.reads);
            assertEquals(version + 1, tile.modifierVersion());
            assertEquals(20, tile.slots().get(0).durationTicks());
            assertTrue(tile.structure().foundModifiers().contains("boost"));
            int energy = f.types.ordinalOf(BuiltinResources.ENERGY);
            assertEquals(0.25, tile.modifiers().resolved().input(energy), 0);
            f.validator.onBlockChanged(world, 0, 0, -20);
            assertEquals(version + 1, tile.modifierVersion());
            f.validator.onChunkUnload(0, -2);
            assertTrue(tile.canRun());
            assertTrue(tile.structure().foundModifiers().isEmpty());
            assertEquals(40, tile.slots().get(0).durationTicks());
            f.validator.onChunkLoad(world, 0, -2);
            assertEquals(20, tile.slots().get(0).durationTicks());
            world.put(0, 0, -1, Blocks.GLASS);
            f.validator.onBlockChanged(world, 0, 0, -1);
            assertTrue(tile.canRun());
            assertEquals(1, tile.sharedHatchIds().length);
            assertEquals(10, tile.slots().get(0).durationTicks());
            assertEquals(2, tile.structure().foundModifiers().size());
            world.put(0, 0, -20, Blocks.AIR);
            world.put(0, 0, -1, Blocks.STONE);
            f.validator.onBlockChanged(world, 0, 0, -20);
            f.validator.onBlockChanged(world, 0, 0, -1);
            assertTrue(tile.canRun());
            assertTrue(tile.structure().foundModifiers().isEmpty());
            assertEquals(40, tile.slots().get(0).durationTicks());
            assertEquals(0, f.index.pendingCount());
            world.put(0, 0, -1, Blocks.AIR);
            f.validator.onBlockChanged(world, 0, 0, -1);
            assertFalse(tile.canRun());
            tile.detach();
        }
    }

    @Test
    public void sparseColorsReachCasingBodyAndCapAndSameStateUpdatesOnlyReadNbtMatchers() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            BlockCasing casing = new BlockCasing();
            BlockHatch hatch = new BlockHatch(f.hatches[0].spec());
            BlockMatcher stone = BlockMatcher.wildcard(Blocks.STONE);
            NBTTagCompound required = new NBTTagCompound();
            required.setInteger("tier", 3);
            StructureBlueprint.Builder builder = StructureBlueprint.builder()
                    .place(1, 0, 0, BlockMatcher.wildcard(casing))
                    .place(2, 0, 0, stone.withNbt(required));
            World world = new World();
            world.nbt = required.copy();
            for (int x = 3; x < 100; x++) {
                builder.place(x, 0, 0, stone);
                world.put(x, 0, 0, Blocks.STONE);
            }
            DynamicPatternSpec.Builder dynamic = DynamicPatternSpec.builder("extension")
                    .start(100, 0, 0)
                    .step(1, 0, 0)
                    .repeats(1, 2)
                    .place(0, 0, 0, BlockMatcher.wildcard(hatch));
            dynamic.end().place(0, 0, 0, BlockMatcher.wildcard(casing));
            MachineDefinition def = new MachineDefinition(
                    f.definition.meta,
                    builder.dynamic(dynamic.build()).build(),
                    f.definition.behavior,
                    f.definition.visual);
            TileController tile = new TileController(def, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            TileCasing core = new TileCasing(), end = new TileCasing();
            world.put(1, 0, 0, casing);
            world.put(2, 0, 0, Blocks.STONE);
            world.put(100, 0, 0, hatch);
            world.put(101, 0, 0, hatch);
            world.put(102, 0, 0, casing);
            world.tiles.put(new BlockPos(1, 0, 0), core);
            world.tiles.put(new BlockPos(100, 0, 0), f.hatches[0]);
            world.tiles.put(new BlockPos(101, 0, 0), f.dynamic[0]);
            world.tiles.put(new BlockPos(102, 0, 0), end);
            f.dynamic[0].setColor(0x102030);
            tile.attach(f.scheduler, f.index, world);
            f.validator.tick(world);
            assertTrue(tile.canRun());
            assertEquals(4, world.tilesRead);
            assertEquals(0x445566, core.color());
            assertEquals(0x445566, end.color());
            assertEquals(0x445566, f.hatches[0].color());
            assertEquals(0x102030, f.dynamic[0].color());
            assertEquals(0x445566, f.dynamic[0].machineColor());
            NBTTagCompound saved = f.dynamic[0].writeToNBT(new NBTTagCompound());
            f.dynamic[1].readFromNBT(saved);
            assertEquals(0x102030, f.dynamic[1].color());
            assertEquals(0x445566, f.dynamic[1].machineColor());
            saved.removeTag("ManualColor");
            saved.removeTag("MachineColor");
            f.dynamic[1].readFromNBT(saved);
            f.dynamic[1].applyMachineColor(1);
            assertEquals(0x102030, f.dynamic[1].color());

            world.reads = world.tilesRead = world.nbtReads = 0;
            for (int i = 0; i < 1000; i++) {
                f.validator.onBlockChanged(world, 1, 0, 0, false);
                f.validator.onBlockChanged(world, 100, 0, 0, false);
                f.validator.onBlockChanged(world, 102, 0, 0, false);
            }
            assertEquals(0, world.reads + world.tilesRead + world.nbtReads);
            assertEquals(0, f.index.pendingCount());
            world.nbt.setInteger("tier", 2);
            f.validator.onBlockChanged(world, 2, 0, 0, false);
            assertEquals(1, world.reads);
            assertEquals(1, world.nbtReads);
            assertEquals(4, world.tilesRead);
            assertFalse(tile.canRun());
            assertEquals(TileCasing.UNDYED, core.machineColor());
            assertEquals(TileCasing.UNDYED, end.machineColor());
            assertEquals(f.hatches[0].spec().color(), f.hatches[0].color());
            assertEquals(0x102030, f.dynamic[0].color());
            assertEquals(f.dynamic[0].spec().color(), f.dynamic[0].machineColor());
            tile.detach();
        }
    }

    private static final String ARM = "'parts':[{'y':-1,'elements':'minecraft:stone'}],"
            + "'dynamic-patterns':[{'name':'arm','minSize':1,'maxSize':4,"
            + "'structure-size-offset-start':{'x':2},'faces':['north','south'],"
            + "'parts':[{'elements':'minecraft:stone','selector-tag':'input'}],"
            + "'parts-end':[{'elements':'minecraft:glass','selector-tag':'input'}]}]";

    @Test
    public void optionalSliceModifiersFollowTheActiveBranchAndKeepTheirHatchRole() {
        String json = ARM.replace(
                "'parts-end':",
                "'modifiers':[{'elements':'minecraft:dirt','description':'body',"
                        + "'modifier':{'target':'duration','multiplier':0.5}},"
                        + "{'y':1,'elements':'minecraft:dirt','description':'extra',"
                        + "'modifier':{'target':'duration','multiplier':0.5}}],'parts-end':");
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            World world = new World();
            world.put(0, -1, 0, Blocks.STONE);
            world.put(2, 0, 0, Blocks.STONE);
            world.put(2, 0, -1, Blocks.GLASS);
            world.put(2, 1, 1, Blocks.DIRT);
            TileController tile =
                    new TileController(parse(json), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            f.validator.tick(world);
            assertTrue(tile.canRun());
            assertTrue(tile.structure().foundModifiers().isEmpty());
            world.put(2, 0, 1, Blocks.DIRT);
            world.put(2, 0, 2, Blocks.GLASS);
            world.tiles.put(new BlockPos(2, 0, 1), f.hatches[0]);
            f.validator.onBlockChanged(world, 2, 0, 1);
            f.validator.tick(world);
            assertEquals(EnumFacing.SOUTH, tile.structure().activePattern(0).facing);
            assertEquals(1, tile.sharedHatchIds().length);
            assertEquals(2, tile.structure().foundModifiers().size());
            assertEquals(0.25, tile.modifiers().resolved().duration, 0);
            world.put(2, 1, 1, Blocks.AIR);
            f.validator.onBlockChanged(world, 2, 1, 1);
            assertTrue(tile.canRun());
            assertEquals(0.5, tile.modifiers().resolved().duration, 0);
            assertEquals(0, f.index.pendingCount());
            tile.detach();
        }
    }

    @Test
    public void extensionEventsGrowBodiesAndCapsAndSelectLongerAlternateFace() {
        for (boolean cap : new boolean[] {false, true}) {
            try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
                String json = cap ? ARM : ARM.substring(0, ARM.indexOf(",'parts-end'")) + "} ]";
                World world = new World();
                world.put(0, -1, 0, Blocks.STONE);
                world.put(2, 0, 0, Blocks.STONE);
                if (cap) {
                    world.put(2, 0, -1, Blocks.GLASS);
                }
                TileController tile =
                        new TileController(parse(json), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
                tile.attach(f.scheduler, f.index, world);
                f.validator.tick(world);
                assertArrayEquals(new int[] {1}, tile.structure().activeDynamicRepeats());
                world.put(2, 0, -1, Blocks.STONE);
                f.validator.onBlockChanged(world, 2, 0, -1);
                if (cap) {
                    world.put(2, 0, -2, Blocks.GLASS);
                    f.validator.onBlockChanged(world, 2, 0, -2);
                }
                assertTrue(tile.canRun());
                f.validator.tick(world);
                assertTrue(tile.canRun());
                assertArrayEquals(new int[] {2}, tile.structure().activeDynamicRepeats());
                world.put(2, 0, 1, Blocks.STONE);
                world.put(2, 0, 2, Blocks.STONE);
                if (cap) {
                    world.put(2, 0, 3, Blocks.GLASS);
                }
                f.validator.onBlockChanged(world, 2, 0, 2);
                assertTrue(tile.canRun());
                f.validator.tick(world);
                assertEquals(EnumFacing.SOUTH, tile.structure().activePattern(0).facing);
                assertArrayEquals(new int[] {3}, tile.structure().activeDynamicRepeats());
                assertEquals(0, f.index.pendingCount());
                tile.detach();
            }
        }
    }

    @Test
    public void bestRotatedFaceDrivesPreviewRoutingPersistenceAndSinglePointValidation() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            MachineDefinition machine = parse(ARM);
            TileController tile = new TileController(machine, EnumFacing.WEST, f.types, new ControllerFixture.Driver());
            World world = new World();
            world.put(0, -1, 0, Blocks.STONE);
            world.put(-1, 0, -2, Blocks.GLASS);
            for (int x = 0; x < 4; x++) {
                world.put(x, 0, -2, x == 3 ? Blocks.GLASS : Blocks.STONE);
                world.tiles.put(new BlockPos(x, 0, -2), new ControllerFixture.Hatch());
            }
            tile.attach(f.scheduler, f.index, world);
            IncrementalStructureValidator validator = new IncrementalStructureValidator(f.index, 1);
            for (int i = 0; i < 20 && f.index.pendingCount() > 0; i++) {
                assertEquals(1, validator.tick(world));
            }
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            assertArrayEquals(new int[] {3}, tile.structure().activeDynamicRepeats());
            assertEquals(EnumFacing.EAST, tile.structure().activePattern(0).facing);
            assertEquals(0, validator.tick(world));
            HatchBusIndex bus = tile.hatches();
            int item = bus.ordinal(BuiltinResources.ITEM);
            int base = bus.bucket(item, HatchRole.HYBRID, "input", 0);
            assertEquals(4, bus.size(base));
            assertEquals(4, bus.sharedHatchIds().length);
            for (int r = 0; r <= 3; r++) {
                int alias = bus.bucket(item, HatchRole.HYBRID, "input_arm_" + (r == 3 ? "end" : r), 0);
                assertEquals(1, bus.size(alias));
                assertSame(bus.handler(base, r), bus.handler(alias, 0));
            }
            CompiledStructure c = tile.structure().compiledStructure();
            PreviewPattern preview = new PreviewPattern(
                    c, tile.structure().activeDynamicRepeats(), tile.structure().activeDynamicDirections());
            assertSame(Blocks.GLASS, preview.at(3, 0, -2).representativeState().getBlock());
            assertNull(preview.at(-1, 0, -2));
            Map<BlockPos, Block> visited = new HashMap<>();
            preview.visit(
                    (x, y, z, id) -> visited.put(
                            new BlockPos(x, y, z),
                            c.matcher(id).representativeState().getBlock()),
                    () -> false);
            assertSame(Blocks.GLASS, visited.get(new BlockPos(3, 0, -2)));
            assertEquals(5, visited.size());
            assertEquals(5, new AssemblyPlan(c, 3).size());
            assertEquals(
                    5,
                    StructureMaterialAggregator.aggregate(c, 3).values().stream()
                            .mapToLong(Long::longValue)
                            .sum());
            NBTTagCompound saved = new NBTTagCompound();
            tile.structure().write(saved);
            TileController copy = new TileController(machine, EnumFacing.WEST, f.types, new ControllerFixture.Driver());
            copy.structure().read(saved);
            assertEquals(EnumFacing.EAST, copy.structure().activePattern(0).facing);

            world.reads = 0;
            validator.onBlockChanged(world, -1, 0, -2);
            assertEquals(0, world.reads);
            BlockPos cap = new BlockPos(3, 0, -2);
            world.tiles.remove(cap);
            validator.onBlockChanged(world, 3, 0, -2);
            assertEquals(1, world.reads);
            assertEquals(-1, bus.bucket(item, HatchRole.HYBRID, "input_arm_end", 0));
            world.tiles.put(cap, new ControllerFixture.Hatch());
            validator.onBlockChanged(world, 3, 0, -2);
            assertEquals(2, world.reads);
            assertTrue(bus.bucket(item, HatchRole.HYBRID, "input_arm_end", 0) >= 0);
            world.put(3, 0, -2, Blocks.AIR);
            validator.onBlockChanged(world, 3, 0, -2);
            assertEquals(3, world.reads);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            tile.detach();
        }
    }

    @Test
    public void vectorOverridesFacesAndCapCanReclaimOnlyTheLastBody() {
        String fields = ARM.replace("'maxSize':4", "'maxSize':3,'structure-size-offset':{'x':16}")
                .replace(
                        "'elements':'minecraft:stone','selector-tag'",
                        "'elements':['minecraft:stone','minecraft:glass'],'selector-tag'");
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            World world = new World();
            world.put(0, -1, 0, Blocks.STONE);
            world.put(2, 0, 0, Blocks.STONE);
            world.put(18, 0, 0, Blocks.STONE);
            world.put(34, 0, 0, Blocks.GLASS);
            TileController tile =
                    new TileController(parse(fields), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            assertNotNull(f.index.getAtChunk(3, 0));
            f.validator.tick(world);
            assertArrayEquals(new int[] {2}, tile.structure().activeDynamicRepeats());
            world.put(34, 0, 0, Blocks.STONE);
            f.validator.onBlockChanged(world, 34, 0, 0);
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            f.validator.tick(world);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(2, 0, 0, Blocks.GLASS);
            f.validator.requestRefresh(tile.structure(), false);
            f.validator.tick(world);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(50, 0, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 50, 0, 0);
            f.validator.tick(world);
            assertArrayEquals(new int[] {3}, tile.structure().activeDynamicRepeats());
            world.put(50, 0, 0, Blocks.AIR);
            f.validator.onBlockChanged(world, 50, 0, 0);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            tile.detach();
        }
    }

    @Test
    public void zeroBodiesStillRequireCapAndConflictingExpansionsAreRejected() {
        String vertical = ARM.replace("'minSize':1", "'minSize':0").replace("'north','south'", "'up','down'");
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            World world = new World();
            world.put(0, -1, 0, Blocks.STONE);
            TileController tile =
                    new TileController(parse(vertical), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            f.validator.tick(world);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(2, 0, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 2, 0, 0);
            f.validator.tick(world);
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            assertArrayEquals(new int[] {0}, tile.structure().activeDynamicRepeats());
            world.put(2, 0, 0, Blocks.STONE);
            world.put(2, -1, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 2, 0, 0);
            f.validator.tick(world);
            assertEquals(EnumFacing.DOWN, tile.structure().activePattern(0).facing);
            assertArrayEquals(new int[] {1}, tile.structure().activeDynamicRepeats());
            tile.detach();
        }
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'y':-1", "'x':2,'z':4")));
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'parts-end':[{", "'parts-end':[{'z':-1,")));
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'south'", "'bad'")));
        assertEquals(
                163,
                parse(ARM.replace("'x':2", "'x':159").replace("'south'", "'east'"))
                        .compiled
                        .get(EnumFacing.NORTH)
                        .maxX);
        assertThrows(
                JsonField.Invalid.class,
                () -> parse(ARM.replace("'x':2", "'x':1020").replace("'south'", "'east'")));
    }

    @Test
    public void statedEndUsesOnlyTheActiveDirectionAndLength() {
        BlockStatedComponent cap = new BlockStatedComponent(new ResourceLocation("mmceu:test_cap"), false);
        DynamicPatternSpec.Builder spec = DynamicPatternSpec.builder("tower")
                .face(EnumFacing.UP)
                .face(EnumFacing.DOWN)
                .start(2, 0, 0)
                .repeats(1, 3)
                .place(0, 0, 0, BlockMatcher.wildcard(Blocks.STONE));
        spec.end().place(0, 0, 0, BlockMatcher.of(cap.getDefaultState()));
        CompiledStructure c = CompiledStructure.compile(
                StructureBlueprint.builder().dynamic(spec.build()).build(), EnumFacing.NORTH);
        World world = new World();
        world.put(2, -2, 0, cap);
        world.put(2, 2, 0, cap);
        c.updateStatedComponents(world, BlockPos.ORIGIN, new int[] {2}, new int[] {1}, true);
        assertEquals(1, world.reads);
        assertSame(cap.getStateFromMeta(1), world.getBlockState(2, -2, 0));
        assertSame(cap.getDefaultState(), world.getBlockState(2, 2, 0));
    }

    @Test
    public void fullWidthPlaneLoadsWithoutAnIndependentBlockQuota() {
        String span = "{'min':-1023,'max':1023}";
        String fields = "'parts':[{'x':" + span + ",'z':" + span + ",'elements':'minecraft:stone'},"
                + "{'x':1023,'z':-1023,'elements':'minecraft:air'}]";
        MachineDefinition def = parse(fields);
        CompiledStructure north = def.compiled.get(EnumFacing.NORTH);
        assertEquals(4_190_208, north.totalBlockCount);
        assertNull(north.matcherAt(0, 0, 0));
        assertEquals(
                Blocks.AIR,
                north.matcherAt(1023, 0, -1023).representativeState().getBlock());
        assertEquals(
                Blocks.STONE,
                north.matcherAt(-1023, 0, 1023).representativeState().getBlock());
        assertEquals(
                Blocks.AIR,
                def.compiled
                        .get(EnumFacing.EAST)
                        .matcherAt(1023, 0, 1023)
                        .representativeState()
                        .getBlock());
    }

    @Test
    public void sparseCornersSurvivePreviewRotationSlotsAndModifiers() {
        MachineDefinition machine = parse(
                "'parts':["
                        + "{'x':-1023,'y':-128,'z':1023,'elements':'minecraft:stone','tag':'edge'},"
                        + "{'x':1023,'y':127,'z':-1023,'elements':'minecraft:glass'}],"
                        + "'modifiers':[{'x':-1023,'y':-128,'z':1023,'elements':'minecraft:dirt','target':'duration','value':0.5}]");
        for (HorizontalRotation rotation : HorizontalRotation.values()) {
            CompiledStructure c = machine.compiled.get(rotation.facing);
            int x = rotation.x(-1023, 1023), z = rotation.z(-1023, 1023);
            assertEquals(2, c.sectionCount());
            assertEquals("edge", c.functionalSlots.at(x, -128, z).selectorTag);
            assertArrayEquals(new int[] {0}, c.modifiersAt(x, -128, z));
            assertNull(c.modifiersAt(x + 2048, -128, z));
            assertNull(c.functionalSlots.at(x, -128, z + 2048));
            var preview = PreviewStructureBuilder.build(
                    new PreviewStructureBuilder.BuildRequest(machine, 0, false, 0, 2, rotation.facing),
                    new java.util.concurrent.atomic.AtomicInteger(2));
            var grid = preview.getGrid();
            assertEquals(new BlockPos(2047, 256, 2047), grid.getSize());
            assertEquals(Blocks.GLASS, grid.getBlockState(-x, 255, -z).getBlock());
            assertEquals(3, grid.getNonEmptySectionIndices().length);
            assertEquals(1, preview.getUpgrades().size());
        }
    }

    @Test
    public void invalidCoordinatesAndTranslatedEndsReportTheMachine() {
        for (String axis : new String[] {
            "'x':1024", "'z':-1024", "'y':-256", "'y':256", "'x':{'min':-2147483648,'max':2147483647}", "'y':[-128,128]"
        }) {
            JsonField.Invalid e = assertThrows(
                    JsonField.Invalid.class, () -> parse("'parts':[{" + axis + ",'elements':'minecraft:stone'}]"));
            assertTrue(e.getMessage(), e.getMessage().contains("press"));
            assertTrue(e.path, e.path.startsWith("$.parts[0]"));
        }
        assertThrows(
                JsonField.Invalid.class,
                () -> parse("'parts':[{'x':1,'y':-255,'elements':'minecraft:stone'},"
                        + "{'z':1,'y':1,'elements':'minecraft:stone'}]"));
        assertThrows(
                JsonField.Invalid.class,
                () -> parse(ARM.replace("'x':2", "'x':1023").replace("'parts-end':[{", "'parts-end':[{'x':1,")));
    }
}
