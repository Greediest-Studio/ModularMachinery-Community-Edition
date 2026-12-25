package com.shiver.mmceu.recipe.loader;

import com.google.gson.JsonParser;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.structure.*;
import com.shiver.mmceu.assembly.AssemblyPlan;
import com.shiver.mmceu.assembly.StructureMaterialAggregator;
import com.shiver.mmceu.client.preview.data.PreviewPattern;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.HatchBusIndex;
import com.shiver.mmceu.structure.*;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.*;

public class MachineStructureParityTest {
    @BeforeClass public static void bootstrap() { Bootstrap.register(); }

    private static MachineDefinition parse(String fields) {
        String json = "{'registryname':'press'," + fields + "}";
        MachineDefinitionIR ir = new MachineJsonParser(new ResourceTypeRegistry())
                .parse("press.json", new JsonField("$", new JsonParser().parse(json.replace('\'', '"'))));
        return new MachineDefinition(ir.meta, ir.blueprint, ir.behavior, ir.visual);
    }

    @Test public void overlaysReplaceSlotsAndKeepPreviewIndependentOfMatching() {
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

    private static final class World implements StructureAccess {
        final Map<BlockPos, IBlockState> cells = new HashMap<>();
        final Map<BlockPos, Object> tiles = new HashMap<>();
        int reads;
        void put(int x, int y, int z, Block block) { cells.put(new BlockPos(x, y, z), block.getDefaultState()); }
        public boolean isChunkLoaded(int x, int z) { return true; }
        public IBlockState getBlockState(int x, int y, int z) {
            reads++;
            return cells.getOrDefault(new BlockPos(x, y, z), Blocks.AIR.getDefaultState());
        }
        public void setComponentState(int x, int y, int z, IBlockState state) { cells.put(new BlockPos(x, y, z), state); }
        public NBTTagCompound getTileNbt(int x, int y, int z) { return null; }
        public Object getTileEntity(int x, int y, int z) { return tiles.get(new BlockPos(x, y, z)); }
    }

    private static final String ARM = "'parts':[{'y':-1,'elements':'minecraft:stone'}],"
            + "'dynamic-patterns':[{'name':'arm','minSize':1,'maxSize':4,"
            + "'structure-size-offset-start':{'x':2},'faces':['north','south'],"
            + "'parts':[{'elements':'minecraft:stone','selector-tag':'input'}],"
            + "'parts-end':[{'elements':'minecraft:glass','selector-tag':'input'}]}]";

    @Test public void bestRotatedFaceDrivesPreviewRoutingPersistenceAndSinglePointValidation() {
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
            for (int i = 0; i < 20 && f.index.pendingCount() > 0; i++) assertEquals(1, validator.tick(world));
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            assertArrayEquals(new int[]{3}, tile.structure().activeDynamicRepeats());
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
            PreviewPattern preview = new PreviewPattern(c, tile.structure().activeDynamicRepeats(),
                    tile.structure().activeDynamicDirections());
            assertSame(Blocks.GLASS, preview.at(3, 0, -2).representativeState().getBlock());
            assertNull(preview.at(-1, 0, -2));
            Map<BlockPos, Block> visited = new HashMap<>();
            preview.visit((x, y, z, id) -> visited.put(new BlockPos(x, y, z),
                    c.matcher(id).representativeState().getBlock()), () -> false);
            assertSame(Blocks.GLASS, visited.get(new BlockPos(3, 0, -2)));
            assertEquals(5, visited.size());
            assertEquals(5, new AssemblyPlan(c, 3).size());
            assertEquals(5, StructureMaterialAggregator.aggregate(c, 3).values().stream().mapToLong(Long::longValue).sum());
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

    @Test public void vectorOverridesFacesAndCapCanReclaimOnlyTheLastBody() {
        String fields = ARM.replace("'maxSize':4", "'maxSize':3,'structure-size-offset':{'x':16}")
                .replace("'elements':'minecraft:stone','selector-tag'", "'elements':['minecraft:stone','minecraft:glass'],'selector-tag'");
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            World world = new World();
            world.put(0, -1, 0, Blocks.STONE);
            world.put(2, 0, 0, Blocks.STONE);
            world.put(18, 0, 0, Blocks.STONE);
            world.put(34, 0, 0, Blocks.GLASS);
            TileController tile = new TileController(parse(fields), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            assertNotNull(f.index.getAtChunk(3, 0));
            f.validator.tick(world);
            assertArrayEquals(new int[]{2}, tile.structure().activeDynamicRepeats());
            world.put(34, 0, 0, Blocks.STONE);
            f.validator.onBlockChanged(world, 34, 0, 0);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(2, 0, 0, Blocks.GLASS);
            f.validator.requestRefresh(tile.structure(), false);
            f.validator.tick(world);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(50, 0, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 50, 0, 0);
            f.validator.tick(world);
            assertArrayEquals(new int[]{3}, tile.structure().activeDynamicRepeats());
            world.put(50, 0, 0, Blocks.AIR);
            f.validator.onBlockChanged(world, 50, 0, 0);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            tile.detach();
        }
    }

    @Test public void zeroBodiesStillRequireCapAndConflictingExpansionsAreRejected() {
        String vertical = ARM.replace("'minSize':1", "'minSize':0").replace("'north','south'", "'up','down'");
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            World world = new World();
            world.put(0, -1, 0, Blocks.STONE);
            TileController tile = new TileController(parse(vertical), EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            f.validator.tick(world);
            assertEquals(StructureState.UNFORMED, tile.structure().structureState());
            world.put(2, 0, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 2, 0, 0);
            f.validator.tick(world);
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            assertArrayEquals(new int[]{0}, tile.structure().activeDynamicRepeats());
            world.put(2, 0, 0, Blocks.STONE);
            world.put(2, -1, 0, Blocks.GLASS);
            f.validator.onBlockChanged(world, 2, 0, 0);
            f.validator.requestRefresh(tile.structure(), false);
            f.validator.tick(world);
            assertEquals(EnumFacing.DOWN, tile.structure().activePattern(0).facing);
            assertArrayEquals(new int[]{1}, tile.structure().activeDynamicRepeats());
            tile.detach();
        }
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'y':-1", "'x':2,'z':4")));
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'parts-end':[{", "'parts-end':[{'z':-1,")));
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'south'", "'bad'")));
        assertThrows(JsonField.Invalid.class, () -> parse(ARM.replace("'x':2", "'x':159").replace("'south'", "'east'")));
    }

    @Test public void statedEndUsesOnlyTheActiveDirectionAndLength() {
        BlockStatedComponent cap = new BlockStatedComponent(new ResourceLocation("mmceu:test_cap"), false);
        DynamicPatternSpec.Builder spec = DynamicPatternSpec.builder("tower").face(EnumFacing.UP).face(EnumFacing.DOWN)
                .start(2, 0, 0).repeats(1, 3).place(0, 0, 0, BlockMatcher.wildcard(Blocks.STONE));
        spec.end().place(0, 0, 0, BlockMatcher.of(cap.getDefaultState()));
        CompiledStructure c = CompiledStructure.compile(StructureBlueprint.builder().dynamic(spec.build()).build(), EnumFacing.NORTH);
        World world = new World();
        world.put(2, -2, 0, cap);
        world.put(2, 2, 0, cap);
        c.updateStatedComponents(world, BlockPos.ORIGIN, new int[]{2}, new int[]{1}, true);
        assertEquals(1, world.reads);
        assertSame(cap.getStateFromMeta(1), world.getBlockState(2, -2, 0));
        assertSame(cap.getDefaultState(), world.getBlockState(2, 2, 0));
    }
}
