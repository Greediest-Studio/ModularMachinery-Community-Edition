package com.shiver.mmceu.structure.validation;

import static com.shiver.mmceu.api.structure.StructureState.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureControllerHost;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.network.PktStructureDiagnostic;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class WorldStructureIndexAndValidatorTest {
    private static BlockMatcher stone;
    private final WorldStructureIndex index = new WorldStructureIndex();
    private final IncrementalStructureValidator validator = new IncrementalStructureValidator(index, 2);
    private final TestWorld world = new TestWorld();

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
        stone = BlockMatcher.wildcard(Blocks.STONE);
    }

    public static class Host implements StructureControllerHost<CompiledStructure> {
        private final CompiledStructure compiled;
        private final int x, y, z;
        private StructureState state, previous;
        public int[] active;
        public int formed, broken, changed, suspended, restored;
        public int lastX, lastY, lastZ;
        public FunctionalSlot lastSlot;
        public StructureDiagnostic diagnostic;

        public Host(CompiledStructure compiled, int x, int y, int z, StructureState initial) {
            this.compiled = compiled;
            this.x = x;
            this.y = y;
            this.z = z;
            state = initial;
            active = new int[compiled.dynamicPatternCount()];
        }

        @Override
        public int originX() {
            return x;
        }

        @Override
        public int originY() {
            return y;
        }

        @Override
        public int originZ() {
            return z;
        }

        @Override
        public CompiledStructure compiledStructure() {
            return compiled;
        }

        @Override
        public StructureState structureState() {
            return state;
        }

        @Override
        public int[] activeDynamicRepeats() {
            return active;
        }

        @Override
        public void onStructureFormed(int[] counts) {
            state = FORMED;
            active = counts;
            formed++;
        }

        @Override
        public void onStructureBroken(StructureDiagnostic d) {
            state = UNFORMED;
            diagnostic = d;
            broken++;
        }

        @Override
        public void onFunctionalSlotChanged(FunctionalSlot slot, int x, int y, int z) {
            lastSlot = slot;
            lastX = x;
            lastY = y;
            lastZ = z;
            changed++;
        }

        @Override
        public void onPartialUnloaded() {
            previous = state;
            state = PARTIAL_UNLOADED;
            suspended++;
        }

        @Override
        public void onChunksRestored() {
            state = previous;
            restored++;
        }

        @Override
        public void onDiagnosticUpdated(StructureDiagnostic d) {
            diagnostic = d;
        }
    }

    private static final class TestWorld implements StructureAccess {
        final LongOpenHashSet unloaded = new LongOpenHashSet();
        final LongOpenHashSet air = new LongOpenHashSet();
        int reads, tags, chunkChecks;
        NBTTagCompound tag;

        @Override
        public boolean isChunkLoaded(int cx, int cz) {
            chunkChecks++;
            return !unloaded.contains(WorldStructureIndex.packChunk(cx, cz));
        }

        @Override
        public IBlockState getBlockState(int x, int y, int z) {
            assertTrue("Read of unloaded column", isChunkLoaded(x >> 4, z >> 4));
            reads++;
            return (air.contains(new BlockPos(x, y, z).toLong()) ? Blocks.AIR : Blocks.STONE).getDefaultState();
        }

        @Override
        public NBTTagCompound getTileNbt(int x, int y, int z) {
            tags++;
            return tag;
        }

        @Override
        public Object getTileEntity(int x, int y, int z) {
            throw new AssertionError("Unexpected tile read");
        }

        void remove(int x, int y, int z) {
            air.add(new BlockPos(x, y, z).toLong());
        }
    }

    private Host register(StructureBlueprint.Builder builder, StructureState initial) {
        Host host = new Host(CompiledStructure.compile(builder.build(), EnumFacing.NORTH), 7, 13, -5, initial);
        index.register(host);
        return host;
    }

    @Test
    public void translatedCornersSpanEightSectionsAndRemovalPreservesOtherHosts() {
        StructureBlueprint.Builder blueprint = StructureBlueprint.builder();
        for (int x : new int[] {1, 15}) {
            for (int y : new int[] {1, 15}) {
                for (int z : new int[] {1, 15}) {
                    blueprint.place(x, y, z, stone);
                }
            }
        }
        Host a = register(blueprint, UNFORMED);
        Host b = register(blueprint, FORMED);
        index.register(a);
        assertEquals(1, a.compiledStructure().sectionCount());
        assertEquals(8, index.sectionCount());
        assertEquals(4, index.chunkCount());
        assertEquals(1, index.pendingCount());
        for (int x : new int[] {8, 22}) {
            for (int y : new int[] {14, 28}) {
                for (int z : new int[] {-4, 10}) {
                    assertArrayEquals(new Object[] {a, b}, index.getAtBlock(x, y, z));
                    assertArrayEquals(new Object[] {a, b}, index.getAtChunk(x >> 4, z >> 4));
                }
            }
        }
        assertNull(index.getAtBlock(-1, 14, -4));
        assertNull(index.getAtChunk(1, -2));
        index.unregister(a);
        assertEquals(0, index.pendingCount());
        assertArrayEquals(new Object[] {b}, index.getAtBlock(22, 28, 10));
        index.unregister(b);
        assertNull(index.getAtBlock(22, 28, 10));
        assertEquals(0, index.size());
        assertEquals(0, index.sectionCount());
        assertEquals(0, index.chunkCount());
        index.register(a);
        index.clear();
        assertEquals(0, validator.tick(world));
        assertEquals(0, index.size());
        assertNull(index.getAtChunk(0, -1));
    }

    @Test
    public void dynamicPrefixStopsAtFirstIncompleteOptionalSliceAndTracksOnlyActiveSlots() {
        DynamicPatternSpec arm = DynamicPatternSpec.builder("arm")
                .start(8, 0, 0)
                .step(16, 0, 0)
                .repeats(1, 4)
                .place(0, 0, 0, stone)
                .slot(1, 0, 0, stone, FunctionalSlotKind.HATCH)
                .build();
        Host h = register(StructureBlueprint.builder().place(1, 0, 0, stone).dynamic(arm), UNFORMED);
        assertNotNull(index.getAtChunk(4, -1));
        world.remove(48, 13, -5);
        assertEquals(2, validator.tick(world));
        assertEquals(2, validator.tick(world));
        assertEquals(2, validator.tick(world));
        assertEquals(UNFORMED, h.structureState());
        assertEquals(1, validator.tick(world));
        assertArrayEquals(new int[] {2}, h.active);
        assertEquals(FORMED, h.structureState());
        assertEquals(0, h.diagnostic.totalFaults);
        validator.onBlockChanged(world, 48, 13, -5);
        validator.onBlockChanged(world, 64, 13, -5);
        assertEquals(7, world.reads);
        validator.onBlockChanged(world, 32, 13, -5);
        assertEquals(1, h.changed);
        assertEquals(32, h.lastX);
        assertEquals(FunctionalSlotKind.HATCH, h.lastSlot.kind);
        world.remove(31, 13, -5);
        validator.onBlockChanged(world, 31, 13, -5);
        assertEquals(UNFORMED, h.structureState());
        assertEquals(1, h.broken);
        assertEquals(31, h.diagnostic.faults.get(0).x);
        assertEquals(StructureDiagnostic.FaultKind.MISSING, h.diagnostic.faults.get(0).kind);
        index.unregister(h);
        assertNull(index.getAtChunk(4, -1));
        assertEquals(0, index.pendingCount());
    }

    @Test
    public void mandatorySlicesBeforeOptionalAndZeroToMaximum() {
        DynamicPatternSpec optional = DynamicPatternSpec.builder("optional")
                .start(1, 0, 0)
                .step(1, 0, 0)
                .repeats(0, 2)
                .place(0, 0, 0, stone)
                .build();
        DynamicPatternSpec required = DynamicPatternSpec.builder("required")
                .start(0, 0, -1)
                .step(0, 0, -1)
                .repeats(2, 3)
                .place(0, 0, 0, stone)
                .build();
        Host h = register(StructureBlueprint.builder().dynamic(optional).dynamic(required), UNFORMED);
        world.remove(7, 13, -6);
        assertEquals(1, validator.tick(world));
        assertEquals(-6, h.diagnostic.faults.get(0).z);
        world.air.clear();
        world.remove(8, 13, -5);
        validator.requestRefresh(h, false);
        assertEquals(2, validator.tick(world));
        assertEquals(2, validator.tick(world));
        assertArrayEquals(new int[] {0, 3}, h.active);
        world.air.clear();
        validator.requestRefresh(h, false);
        assertEquals(2, validator.tick(world));
        assertEquals(2, validator.tick(world));
        assertEquals(1, validator.tick(world));
        assertArrayEquals(new int[] {2, 3}, h.active);
    }

    @Test
    public void hotSwapUsesOneCellAndNbtOnlyWhenRequired() {
        NBTTagCompound expected = new NBTTagCompound();
        expected.setInteger("tier", 4);
        Host h = register(
                StructureBlueprint.builder()
                        .slot(1, 0, 0, stone, FunctionalSlotKind.HATCH)
                        .place(4, 0, 0, stone.withNbt(expected)),
                FORMED);
        validator.onBlockChanged(world, 9, 13, -5);
        assertEquals(0, world.reads);
        validator.onBlockChanged(world, 8, 13, -5);
        assertEquals(1, world.reads);
        assertEquals(1, h.changed);
        assertEquals(0, world.tags);
        assertEquals(FORMED, h.structureState());
        world.remove(8, 13, -5);
        validator.onBlockChanged(world, 8, 13, -5);
        assertEquals(1, h.broken);
        assertEquals(UNFORMED, h.structureState());
        assertEquals(0, world.tags);
        world.air.clear();
        world.tag = expected;
        validator.onBlockChanged(world, 8, 13, -5);
        assertEquals(2, validator.tick(world));
        assertEquals(1, world.tags);
        world.tag = null;
        validator.onBlockChanged(world, 11, 13, -5);
        assertEquals(2, world.tags);
        assertEquals(StructureDiagnostic.FaultKind.WRONG_NBT, h.diagnostic.faults.get(0).kind);
    }

    @Test
    public void suspendOnceAndRestoreOnlyWhenAllColumnsAreLoaded() {
        Host h = register(StructureBlueprint.builder().place(1, 0, 0, stone).place(12, 0, 0, stone), FORMED);
        world.unloaded.add(WorldStructureIndex.packChunk(0, -1));
        world.unloaded.add(WorldStructureIndex.packChunk(1, -1));
        validator.onChunkUnload(0, -1);
        validator.onChunkUnload(0, -1);
        validator.onChunkUnload(1, -1);
        assertEquals(1, h.suspended);
        assertEquals(PARTIAL_UNLOADED, h.structureState());
        validator.onChunkLoad(world, 0, -1);
        world.unloaded.remove(WorldStructureIndex.packChunk(1, -1));
        validator.onChunkLoad(world, 1, -1);
        assertEquals(0, h.restored);
        world.unloaded.clear();
        validator.onChunkLoad(world, 0, -1);
        assertEquals(1, h.restored);
        assertEquals(FORMED, h.structureState());
        assertEquals(0, h.broken);
        assertEquals(0, world.reads);
    }

    @Test
    public void scanSuspendsWithoutReadingAndRestartsWhenEarlierCellsChange() {
        Host h = register(
                StructureBlueprint.builder()
                        .place(1, 0, 0, stone)
                        .place(2, 0, 0, stone)
                        .place(12, 0, 0, stone),
                UNFORMED);
        world.unloaded.add(WorldStructureIndex.packChunk(1, -1));
        assertEquals(0, validator.tick(world));
        assertEquals(PARTIAL_UNLOADED, h.structureState());
        assertEquals(0, world.reads);
        world.unloaded.clear();
        validator.onChunkLoad(world, 1, -1);
        assertEquals(2, validator.tick(world));
        world.remove(8, 13, -5);
        validator.onBlockChanged(world, 8, 13, -5);
        assertEquals(1, validator.tick(world));
        assertEquals(UNFORMED, h.structureState());
        assertEquals(0, h.formed);
        assertEquals(8, h.diagnostic.faults.get(0).x);
    }

    @Test
    public void backoffCappedAt160AndPlacementOrRefreshWakesOnNextTick() {
        Host h = register(StructureBlueprint.builder().place(1, 0, 0, stone).place(3, 0, 0, stone), UNFORMED);
        world.remove(8, 13, -5);
        assertEquals(1, validator.tick(world));
        for (int period : new int[] {20, 40, 80, 160, 160}) {
            validator.onBlockChanged(world, 7, 13, -5);
            for (int i = 1; i < period; i++) {
                assertEquals(0, validator.tick(world));
            }
            assertEquals(1, validator.tick(world));
        }
        validator.onBlockChanged(world, 9, 13, -5);
        assertEquals(1, validator.tick(world));
        for (int i = 1; i < 20; i++) {
            assertEquals(0, validator.tick(world));
        }
        assertEquals(1, validator.tick(world));
        validator.requestRefresh(h, false);
        assertEquals(1, validator.tick(world));
    }

    @Test
    public void retriesOnlyTheLastFaultAndVerifiesTheEntireRepairWithinBudget() {
        var layout = StructureBlueprint.builder();
        for (int i = 1; i <= 6; i++) layout.place(i, 0, 0, stone);
        Host host = register(layout, UNFORMED);
        world.remove(13, 13, -5);
        for (int i = 0; i < 3; i++) assertEquals(2, validator.tick(world));
        assertEquals(6, world.reads);
        assertEquals(13, host.diagnostic.faults.get(0).x);
        for (int i = 1; i < 20; i++) assertEquals(0, validator.tick(world));
        assertEquals(1, validator.tick(world));
        assertEquals(7, world.reads);
        world.remove(9, 13, -5);
        validator.onBlockChanged(world, 9, 13, -5);
        assertEquals(1, validator.tick(world));
        assertEquals(UNFORMED, host.structureState());

        // The old fault was repaired without a notification. The next retry must find the new one.
        world.air.remove(new BlockPos(13, 13, -5).toLong());
        for (int i = 1; i < 20; i++) assertEquals(0, validator.tick(world));
        assertEquals(2, validator.tick(world));
        assertEquals(1, validator.tick(world));
        assertEquals(9, host.diagnostic.faults.get(0).x);
        assertEquals(0, host.formed);

        world.air.clear();
        validator.onBlockChanged(world, 9, 13, -5);
        IncrementalStructureValidator single = new IncrementalStructureValidator(index, 1);
        for (int i = 0; i < 6; i++) {
            assertEquals(1, single.tick(world));
            assertEquals(0, host.formed);
        }
        assertEquals(1, single.tick(world));
        assertEquals(1, host.formed);
        assertEquals(0, index.pendingCount());
    }

    @Test
    public void cachedFaultDoesNotHideDiagnosticsOrReadUnloadedChunks() {
        Host host = register(StructureBlueprint.builder().place(1, 0, 0, stone).place(12, 0, 0, stone), FORMED);
        world.remove(19, 13, -5);
        validator.onBlockChanged(world, 19, 13, -5);
        world.remove(8, 13, -5);
        StructureDiagnostic[] received = {null};
        assertTrue(validator.requestDiagnostic(host, java.util.UUID.randomUUID(), value -> received[0] = value));
        assertEquals(2, validator.tick(world));
        assertEquals(2, received[0].totalFaults);
        assertEquals(8, received[0].faults.get(0).x);
        assertEquals(19, received[0].faults.get(1).x);
        assertEquals(1, host.broken);

        world.unloaded.add(WorldStructureIndex.packChunk(0, -1));
        validator.onChunkUnload(0, -1);
        for (int i = 0; i < 25; i++) assertEquals(0, validator.tick(world));
        assertEquals(PARTIAL_UNLOADED, host.structureState());
        world.unloaded.clear();
        world.air.clear();
        validator.onChunkLoad(world, 0, -1);
        assertEquals(2, validator.tick(world));
        assertEquals(1, validator.tick(world));
        assertEquals(1, host.formed);
    }

    @Test
    public void brokenRetryOnlyChecksFaultColumnAndRequiresEveryColumnBeforeResuming() {
        var blueprint = StructureBlueprint.builder();
        for (int i = 1; i <= 32; i++) blueprint.place(i * 16, 0, 0, stone);
        Host host = register(blueprint, FORMED);
        int last = 7 + 32 * 16;
        world.remove(last, 13, -5);
        validator.onBlockChanged(world, last, 13, -5);
        world.chunkChecks = 0;
        for (int i = 0; i < 20; i++) validator.tick(world);
        assertEquals(2, world.reads);
        assertEquals(2, world.chunkChecks);

        // Missed unload event for the failed position must not lead to a world read.
        world.unloaded.add(WorldStructureIndex.packChunk(32, -1));
        for (int i = 0; i < 40; i++) validator.tick(world);
        assertEquals(2, world.reads);
        assertEquals(PARTIAL_UNLOADED, host.structureState());
        world.unloaded.clear();
        validator.onChunkLoad(world, 32, -1);
        world.air.clear();
        world.unloaded.add(WorldStructureIndex.packChunk(1, -1));
        assertEquals(1, validator.tick(world));
        assertEquals(PARTIAL_UNLOADED, host.structureState());
        assertEquals(0, host.formed);
        world.unloaded.clear();
        validator.onChunkLoad(world, 1, -1);
        for (int i = 0; i < 18; i++) validator.tick(world);
        assertEquals(1, host.formed);
    }

    @Test
    public void retryProbesOnlyTheKnownFaultThenChecksEarlierScriptsAndNbtOnceAfterRepair() {
        int[] calls = {0};
        var nbt = new NBTTagCompound();
        nbt.setInteger("tier", 1);
        world.tag = nbt;
        Host host = register(
                StructureBlueprint.builder()
                        .place(1, 0, 0, stone.withPredicate("check", (state, tag) -> ++calls[0] > 0))
                        .place(2, 0, 0, stone.withNbt(nbt))
                        .place(3, 0, 0, stone),
                UNFORMED);
        world.remove(10, 13, -5);
        assertEquals(2, validator.tick(world));
        assertEquals(1, validator.tick(world));
        world.tag = null;
        int tags = world.tags;
        for (int i = 1; i < 20; i++) assertEquals(0, validator.tick(world));
        assertEquals(1, validator.tick(world));
        assertEquals(1, calls[0]);
        assertEquals(tags, world.tags);
        assertEquals(10, host.diagnostic.faults.get(0).x);

        world.air.clear();
        validator.onBlockChanged(world, 10, 13, -5);
        assertEquals(2, validator.tick(world));
        assertEquals(1, validator.tick(world));
        assertEquals(2, calls[0]);
        assertEquals(tags * 2, world.tags);
        assertEquals(9, host.diagnostic.faults.get(0).x);
        assertEquals(StructureDiagnostic.FaultKind.WRONG_NBT, host.diagnostic.faults.get(0).kind);
    }

    @Test
    public void mixedCoreRetrySkipsPlainCellsButRechecksLiveDataAndVerifiesRepair() {
        var tag = new NBTTagCompound();
        tag.setInteger("tier", 2);
        world.tag = tag;
        var layout = StructureBlueprint.builder().place(1, 0, 0, stone.withNbt(tag));
        for (int i = 2; i <= 24; i++) layout.place(i, 0, 0, stone);
        layout.dynamic(DynamicPatternSpec.builder("extension")
                .start(25, 0, 0)
                .step(1, 0, 0)
                .repeats(1, 2)
                .place(0, 0, 0, stone)
                .build());
        Host host = register(layout, UNFORMED);
        world.remove(31, 13, -5);
        for (int i = 0; i < 12; i++) assertEquals(2, validator.tick(world));
        assertEquals(24, world.reads);
        var one = new IncrementalStructureValidator(index, 1);
        for (int i = 1; i < 20; i++) assertEquals(0, one.tick(world));
        assertEquals(1, one.tick(world));
        assertEquals(0, one.tick(world));
        assertEquals(25, world.reads);
        assertEquals(1, world.tags);
        assertEquals(UNFORMED, host.structureState());
        world.air.clear();
        world.remove(12, 13, -5);
        validator.onBlockChanged(world, 31, 13, -5);
        for (int i = 0; i < 4; i++) validator.tick(world);
        assertEquals(12, host.diagnostic.faults.get(0).x);
        assertEquals(0, host.formed);
    }

    @Test
    public void changesWhileSuspendedAreRecheckedAfterLastLoad() {
        Host h = register(StructureBlueprint.builder().place(1, 0, 0, stone).place(12, 0, 0, stone), FORMED);
        world.unloaded.add(WorldStructureIndex.packChunk(1, -1));
        validator.onChunkUnload(1, -1);
        world.remove(8, 13, -5);
        validator.onBlockChanged(world, 8, 13, -5);
        assertEquals(0, validator.tick(world));
        assertEquals(PARTIAL_UNLOADED, h.structureState());
        assertEquals(0, h.broken);
        world.unloaded.clear();
        validator.onChunkLoad(world, 1, -1);
        assertEquals(FORMED, h.structureState());
        assertEquals(1, validator.tick(world));
        assertEquals(UNFORMED, h.structureState());
        assertEquals(1, h.broken);
    }

    @Test
    public void quotaIsSharedAcrossMultipleHostsAndCancelledOnUnregister() {
        StructureBlueprint.Builder b = StructureBlueprint.builder()
                .place(1, 0, 0, stone)
                .place(2, 0, 0, stone)
                .place(3, 0, 0, stone);
        Host a = register(b, UNFORMED);
        Host survivor = register(b, UNFORMED);
        assertEquals(2, validator.tick(world));
        assertEquals(2, validator.tick(world));
        index.unregister(a);
        assertEquals(1, validator.tick(world));
        assertEquals(0, a.formed);
        assertEquals(1, survivor.formed);
        assertEquals(0, index.pendingCount());
    }

    @Test
    public void diagnosticScanCountsEveryFaultAndKeepsOnlyFirstSixteen() {
        StructureBlueprint.Builder b = StructureBlueprint.builder();
        for (int i = 1; i <= 25; i++) {
            b.place(i, 0, 0, stone);
            world.remove(7 + i, 13, -5);
        }
        Host h = register(b, UNFORMED);
        assertEquals(1, validator.tick(world));
        assertEquals(1, h.diagnostic.totalFaults);
        validator.requestRefresh(h, true);
        for (int i = 0; i < 12; i++) {
            assertEquals(2, validator.tick(world));
        }
        assertEquals(1, validator.tick(world));
        assertEquals(25, h.diagnostic.totalFaults);
        assertEquals(16, h.diagnostic.faults.size());
        assertEquals(8, h.diagnostic.faults.get(0).x);
        assertEquals(23, h.diagnostic.faults.get(15).x);
    }

    @Test
    public void packetPreservesCoordinatesFacingIdAndFaults() {
        StructureDiagnostic.Builder builder = new StructureDiagnostic.Builder();
        for (int i = 0; i < 23; i++) {
            builder.add(-i, 45, 9, StructureDiagnostic.FaultKind.WRONG_BLOCK, "外壳");
        }
        BlockPos pos = new BlockPos(-320, 66, -2);
        ResourceLocation id = new ResourceLocation("mmceu:mill");
        for (EnumFacing facing : EnumFacing.Plane.HORIZONTAL) {
            ByteBuf buf = Unpooled.buffer();
            try {
                PktStructureDiagnostic packet = new PktStructureDiagnostic(pos, id, facing, builder.build());
                packet.toBytes(buf);
                PktStructureDiagnostic copy = new PktStructureDiagnostic();
                copy.fromBytes(buf);
                assertEquals(pos, copy.controllerPos());
                assertEquals(facing, copy.facing());
                assertEquals(id, copy.machineId());
                assertEquals(packet.diagnostic(), copy.diagnostic());
                assertFalse(buf.isReadable());
            } finally {
                buf.release();
            }
        }
    }

    @Test
    public void fullAndIncrementalChecksPassWorldCoordinatesToTheSamePredicate() {
        int[] calls = {0};
        BlockMatcher checked = stone.withPredicate("world", new com.shiver.mmceu.api.structure.BlockPredicate() {
            @Override
            public boolean test(net.minecraft.block.state.IBlockState state, NBTTagCompound data) {
                throw new AssertionError("Lost world access");
            }

            @Override
            public boolean test(
                    StructureAccess access,
                    int x,
                    int y,
                    int z,
                    net.minecraft.block.state.IBlockState state,
                    NBTTagCompound data) {
                assertSame(world, access);
                assertEquals(8, x);
                assertEquals(13, y);
                assertEquals(-5, z);
                calls[0]++;
                return true;
            }
        });
        Host host = register(StructureBlueprint.builder().place(1, 0, 0, checked), UNFORMED);
        assertEquals(1, validator.tick(world));
        assertEquals(FORMED, host.structureState());
        validator.onBlockChanged(world, 8, 13, -5);
        assertEquals(2, calls[0]);
    }

    @Test
    public void longDynamicArmKeepsEverySlotBeyondByteRangeAndBreaksAtFarEnd() {
        var arm = DynamicPatternSpec.builder("wide")
                .start(-1023, 0, 1)
                .step(1, 0, 0)
                .repeats(1, 2047)
                .place(0, 0, 0, stone)
                .slot(0, 1, 0, stone, FunctionalSlotKind.HATCH)
                .build();
        Host host = register(StructureBlueprint.builder().dynamic(arm), UNFORMED);
        // This checks the exact rank across a cell quota. Time-based yields have separate coverage.
        var scan = new IncrementalStructureValidator(index, 2048, () -> 0L);
        assertEquals(2048, scan.tick(world));
        assertEquals(UNFORMED, host.structureState());
        assertEquals(2046, scan.tick(world));
        assertEquals(FORMED, host.structureState());
        assertArrayEquals(new int[] {2047}, host.active);
        for (int r : new int[] {0, 254, 255, 256, 511, 1024, 2046}) {
            int x = 7 - 1023 + r;
            scan.onBlockChanged(world, x, 14, -4);
            assertEquals(x, host.lastX);
            assertEquals(14, host.lastY);
        }
        assertEquals(7, host.changed);
        world.remove(1030, 13, -4);
        scan.onBlockChanged(world, 1030, 13, -4);
        assertEquals(UNFORMED, host.structureState());
        assertEquals(1, host.broken);
    }

    @Test
    public void scansResumeWithoutRecheckingEveryColumnAndValidateAgainBeforeFormation() {
        StructureBlueprint.Builder b = StructureBlueprint.builder();
        for (int i = 1; i <= 32; i++) b.place(i * 16, 0, 0, stone);
        Host host = register(b, UNFORMED);
        assertEquals(2, validator.tick(world));
        int initialChecks = world.chunkChecks;
        for (int i = 0; i < 14; i++) {
            assertEquals(2, validator.tick(world));
        }
        assertTrue(world.chunkChecks - initialChecks < 3 * 32);
        // The first column disappeared without notification after being checked.
        world.unloaded.add(WorldStructureIndex.packChunk(1, -1));
        assertEquals(2, validator.tick(world));
        assertEquals(PARTIAL_UNLOADED, host.structureState());
        assertEquals(0, host.formed);
        world.unloaded.clear();
        validator.onChunkLoad(world, 1, -1);
        for (int i = 0; i < 16; i++) {
            assertEquals(2, validator.tick(world));
        }
        assertEquals(1, host.formed);
        assertEquals(64, world.reads);
    }

    @Test
    public void sharedClockStopsExpensivePredicatesAndLetsQueuedControllersTakeTurns() {
        long[] time = {0};
        BlockMatcher slow = stone.withPredicate("slow", (state, nbt) -> {
            time[0] += 4_000_000L;
            return true;
        });
        IncrementalStructureValidator timed = new IncrementalStructureValidator(index, 100, () -> time[0]);
        Host first = register(StructureBlueprint.builder().place(1, 0, 0, slow).place(2, 0, 0, slow), UNFORMED);
        Host second = register(StructureBlueprint.builder().place(1, 0, 0, stone), UNFORMED);
        assertEquals(1, timed.tick(world));
        assertEquals(UNFORMED, first.structureState());
        assertEquals(UNFORMED, second.structureState());
        assertEquals(2, timed.tick(world));
        assertEquals(1, second.formed);
        assertEquals(1, first.formed);
        assertEquals(3, world.reads);
    }

    @Test
    public void missingDistantColumnSuspendsButAnEmptyGapDoesNot() {
        Host host = register(
                StructureBlueprint.builder().place(-1023, 0, 1023, stone).place(1023, 0, -1023, stone), UNFORMED);
        assertEquals(2, index.chunkCount());
        int cx = (7 + 1023) >> 4, cz = (-5 - 1023) >> 4;
        world.unloaded.add(WorldStructureIndex.packChunk(10, 10));
        world.unloaded.add(WorldStructureIndex.packChunk(cx, cz));
        assertEquals(0, validator.tick(world));
        assertEquals(PARTIAL_UNLOADED, host.structureState());
        assertEquals(0, world.reads);
        world.unloaded.remove(WorldStructureIndex.packChunk(cx, cz));
        validator.onChunkLoad(world, cx, cz);
        assertEquals(2, validator.tick(world));
        assertEquals(FORMED, host.structureState());
    }

    @Test
    public void followingSmallHostGetsAShareAndOrdinaryCellsBatchClockReads() {
        int[] samples = {0};
        IncrementalStructureValidator timed = new IncrementalStructureValidator(index, 256, () -> {
            samples[0]++;
            return 0L;
        });
        StructureBlueprint.Builder layout = StructureBlueprint.builder();
        for (int i = 1; i <= 256; i++) layout.place(i, 0, 0, stone);
        Host large = register(layout, UNFORMED);
        Host small = register(StructureBlueprint.builder().place(1, 0, 0, stone), UNFORMED);
        assertEquals(256, timed.tick(world));
        assertEquals(1, small.formed);
        assertEquals(0, large.formed);
        assertTrue(samples[0] < 12);
        assertEquals(1, timed.tick(world));
        assertEquals(1, large.formed);
    }

    @Test
    public void sameStateEventsOnlyReachStructuresWatchingTileData() {
        Host plain = register(StructureBlueprint.builder().place(1, 0, 0, stone), FORMED);
        assertFalse(index.watchesTileNbt());
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("type", 1);
        Host watched = register(StructureBlueprint.builder().place(1, 0, 0, stone.withNbt(tag)), FORMED);
        assertTrue(index.watchesTileNbt());
        validator.onBlockChanged(world, 8, 13, -5, false);
        assertEquals(1, world.reads);
        assertEquals(1, world.tags);
        assertEquals(1, watched.broken);
        assertEquals(0, plain.broken);
        index.unregister(watched);
        assertFalse(index.watchesTileNbt());
    }

    @Test
    public void expensiveFirstSetupStillAdvancesOneCellBeforeYielding() {
        int[] samples = {0};
        IncrementalStructureValidator timed =
                new IncrementalStructureValidator(index, 100, () -> ++samples[0] <= 2 ? 0L : 4_000_000L);
        Host host = register(StructureBlueprint.builder().place(1, 0, 0, stone).place(2, 0, 0, stone), UNFORMED);
        assertEquals(1, timed.tick(world));
        assertEquals(0, host.formed);
        assertEquals(1, timed.tick(world));
        assertEquals(1, host.formed);
    }

    @Test
    public void unfinishedScanReclaimsBudgetAfterDueFailedCellsWithoutRepeatingBackoff() {
        long[] time = {0};
        var timed = new IncrementalStructureValidator(index, 512, () -> time[0]);
        var slow = stone.withPredicate("cost", (state, nbt) -> {
            time[0] += 10_000L;
            return true;
        });
        var layout = StructureBlueprint.builder();
        for (int i = 1; i <= 400; i++) layout.place(i, 0, 0, slow);
        Host large = register(layout, UNFORMED);
        var small = StructureBlueprint.builder().place(1, 1, 0, stone);
        for (int i = 0; i < 29; i++) register(small, UNFORMED);
        world.remove(8, 13, -5);
        world.remove(8, 14, -5);
        assertEquals(30, timed.tick(world));
        for (int i = 1; i < 20; i++) assertEquals(0, timed.tick(world));
        // Only the large host can recover. The other 29 each need one retry.
        world.air.remove(new BlockPos(8, 13, -5).toLong());
        timed.requestRefresh(large, false);
        time[0] = 0;
        assertEquals(329, timed.tick(world));
        assertEquals(3_000_000L, time[0]);
        assertEquals(0, large.formed);
        assertEquals(100, timed.tick(world));
        assertEquals(1, large.formed);
        assertEquals(29, index.pendingCount());
        for (int i = 2; i < 40; i++) assertEquals(0, timed.tick(world));
    }

    @Test
    public void scanCallbackCanCancelOrReplaceAContinuationWithoutRunningFreshWorkThisTick() {
        var timed = new IncrementalStructureValidator(index, 12, () -> 0L);
        var layout = StructureBlueprint.builder();
        for (int i = 1; i <= 8; i++) layout.place(i, 0, 0, stone);
        Host refreshed = register(layout, UNFORMED);
        Host removed = register(layout, UNFORMED);
        var trigger = stone.withPredicate("refresh", (state, nbt) -> {
            timed.requestRefresh(refreshed, false);
            index.unregister(removed);
            register(StructureBlueprint.builder().place(1, 0, 0, stone), UNFORMED);
            return true;
        });
        register(StructureBlueprint.builder().place(1, 0, 0, trigger), UNFORMED);
        assertEquals(9, timed.tick(world));
        assertEquals(0, refreshed.formed);
        assertEquals(2, index.pendingCount());
        assertEquals(9, timed.tick(world));
        assertEquals(1, refreshed.formed);
        assertEquals(0, removed.formed);
        assertEquals(0, index.pendingCount());
    }

    @Test
    public void sleepingRetriesDoNotDivideTheReadyHostsCellOrTimeBudget() {
        long[] time = {0};
        var timed = new IncrementalStructureValidator(index, 128, () -> time[0]);
        var slow = stone.withPredicate("cost", (state, nbt) -> {
            time[0] += 10_000L;
            return true;
        });
        var layout = StructureBlueprint.builder();
        for (int i = 1; i <= 128; i++) layout.place(i, 0, 0, slow);
        Host ready = register(layout, UNFORMED);
        var small = StructureBlueprint.builder().place(1, 0, 0, stone);
        for (int i = 0; i < 99; i++) register(small, UNFORMED);
        world.remove(8, 13, -5);
        assertEquals(100, timed.tick(world));
        world.air.clear();
        timed.requestRefresh(ready, false);
        assertEquals(128, timed.tick(world));
        assertEquals(1, ready.formed);
        for (int i = 2; i < 20; i++) assertEquals(0, timed.tick(world));
        assertEquals(128, timed.tick(world));
        assertEquals(70, timed.tick(world));
        assertEquals(0, index.pendingCount());
    }

    @Test
    public void dynamicFailedCellSkipsFixedCoreOnBackoffRetry() {
        var layout = StructureBlueprint.builder();
        for (int i = 1; i <= 20; i++) layout.place(i, 0, 0, stone);
        var arm = DynamicPatternSpec.builder("arm")
                .start(21, 0, 0)
                .step(1, 0, 0)
                .repeats(1, 3)
                .place(0, 0, 0, stone);
        arm.end().place(0, 1, 0, stone);
        layout.dynamic(arm.build());
        Host host = register(layout, UNFORMED);
        var full = new IncrementalStructureValidator(index, 100);
        // Case 1: mandatory dynamic repeat 0 missing.
        world.remove(28, 13, -5);
        assertEquals(21, full.tick(world));
        assertEquals(21, world.reads);
        for (int i = 1; i < 20; i++) assertEquals(0, full.tick(world));
        assertEquals(1, full.tick(world));
        assertEquals(22, world.reads);

        // Case 2: repeat 0 valid, repeat 1 missing both slice and end cap.
        world.air.clear();
        world.remove(29, 13, -5);
        world.remove(29, 14, -5);
        full.onBlockChanged(world, 28, 13, -5);
        world.reads = 0;
        full.tick(world);
        assertEquals(UNFORMED, host.structureState());
        int readsAfterScan = world.reads;
        assertTrue(readsAfterScan >= 23);
        for (int i = 1; i < 20; i++) assertEquals(0, full.tick(world));
        full.tick(world);
        assertEquals(readsAfterScan + 2, world.reads);

        // Repairing only the end cap forms with repeats = 1.
        world.air.remove(new BlockPos(29, 14, -5).toLong());
        full.onBlockChanged(world, 29, 14, -5);
        full.tick(world);
        assertEquals(FORMED, host.structureState());
        assertArrayEquals(new int[] {1}, host.active);
    }

    @Test
    public void watchesTileNbtIsScopedToSectionsContainingNbtCells() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("type", 1);
        Host watched = register(
                StructureBlueprint.builder().place(1, 0, 0, stone.withNbt(tag)).place(20, 0, 0, stone), FORMED);
        assertTrue(index.watchesTileNbt());
        assertTrue(index.watchesTileNbt(8, 13, -5));
        assertFalse(index.watchesTileNbt(27, 13, -5));
        assertFalse(index.watchesTileNbt(1000, 64, 1000));
        index.unregister(watched);
        assertFalse(index.watchesTileNbt());
        assertFalse(index.watchesTileNbt(8, 13, -5));
    }

    @Test
    public void compiledStructurePrecomputesOnlyNbtCoreCells() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("type", 1);
        var layout = StructureBlueprint.builder().place(1, 0, 0, stone.withNbt(tag));
        for (int i = 2; i <= 30; i++) {
            layout.place(i, 0, 0, stone.withPredicate("plain", (s, n) -> true));
        }
        CompiledStructure compiled = CompiledStructure.compile(layout.build(), EnumFacing.NORTH);
        assertEquals(1, compiled.nbtCellCount());
        assertEquals(new BlockPos(1, 0, 0), compiled.nbtCell(0));
    }

    @Test
    public void dynamicMaxRepeatsFallbackSkipsCoreAndBudgetedMultiWitnessRetryResumes() {
        var layout = StructureBlueprint.builder();
        for (int i = 1; i <= 20; i++) layout.place(i, 0, 0, stone);
        var arm = DynamicPatternSpec.builder("arm")
                .start(21, 0, 0)
                .step(1, 0, 0)
                .repeats(0, 2)
                .place(0, 0, 0, stone);
        arm.end().place(0, 1, 0, stone);
        layout.dynamic(arm.build());
        Host host = register(layout, UNFORMED);
        var full = new IncrementalStructureValidator(index, 100);
        // Repeats 0 and 1 match (reaching maxRepeats = 2), but end is missing at offsets 2 and 1.
        world.remove(30, 14, -5);
        world.remove(29, 14, -5);
        full.tick(world);
        assertEquals(UNFORMED, host.structureState());
        int afterScan = world.reads;
        assertTrue(afterScan >= 24);
        // With a 1-cell budget, the 2-witness retry spans two ticks (1 cell each) without rescanning core.
        var single = new IncrementalStructureValidator(index, 1);
        for (int i = 1; i < 20; i++) assertEquals(0, single.tick(world));
        assertEquals(1, single.tick(world));
        assertEquals(afterScan + 1, world.reads);
        assertEquals(1, single.tick(world));
        assertEquals(afterScan + 2, world.reads);
        assertEquals(UNFORMED, host.structureState());

        // Breaking slice 0 lets the structure shorten to repeats = 0 where end at offset 0 (28, 14, -5) is present.
        world.remove(28, 13, -5);
        full.onBlockChanged(world, 28, 13, -5);
        full.tick(world);
        assertEquals(FORMED, host.structureState());
        assertArrayEquals(new int[] {0}, host.active);
    }
}
