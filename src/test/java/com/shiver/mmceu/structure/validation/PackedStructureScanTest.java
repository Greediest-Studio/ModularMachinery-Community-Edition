package com.shiver.mmceu.structure.validation;

import static org.junit.Assert.*;

import com.shiver.mmceu.LoadedChunkWorld;
import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import org.junit.BeforeClass;
import org.junit.Test;

public class PackedStructureScanTest {
    private static IBlockState stone;
    private final LoadedChunkWorld world = new LoadedChunkWorld();
    private final WorldStructureAccess access = new WorldStructureAccess(world);

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        stone = Blocks.STONE.getDefaultState();
    }

    // All cells are in a single blueprint section but span 8 actual world sections.
    private SlicedScanSession box(BlockMatcher matcher, boolean diagnostic) {
        StructureBlueprint.Builder builder = StructureBlueprint.builder();
        for (int y = 0; y < 3; y++) {
            for (int z = 0; z < 5; z++) {
                for (int x = 1; x < 16; x++) {
                    builder.place(x, y, z, matcher);
                    world.put(x - 7, y + 31, z - 2, stone);
                }
            }
        }
        return session(builder, diagnostic);
    }

    private SlicedScanSession session(StructureBlueprint.Builder builder, boolean diagnostic) {
        CompiledStructure compiled = CompiledStructure.compile(builder.build(), EnumFacing.NORTH);
        return new SlicedScanSession(
                new WorldStructureIndexAndValidatorTest.Host(compiled, -7, 31, -2, StructureState.UNFORMED),
                diagnostic);
    }

    private int advance(SlicedScanSession scan, int cells) {
        ScanBudget budget = new ScanBudget(cells, () -> 0L);
        scan.advance(access, budget);
        return budget.used();
    }

    @Test
    public void partialRowsReopenReplacedStorageAndStopAtFirstFailure() {
        SlicedScanSession scan = box(BlockMatcher.of(stone), false);
        assertEquals(7, advance(scan, 7));
        assertFalse(scan.complete());
        Chunk chunk = world.chunks.get(ChunkPos.asLong(0, -1));
        ExtendedBlockStorage replacement = new ExtendedBlockStorage(16, false);
        chunk.getBlockStorageArray()[1] = replacement;
        replacement.set(1, 15, 14, stone);
        assertEquals(2, advance(scan, 60));
        assertTrue(scan.complete());
        assertTrue(scan.failed());
        StructureDiagnostic.Fault fault = scan.diagnostic().faults.get(0);
        assertEquals(2, fault.x);
        assertEquals(31, fault.y);
        assertEquals(-2, fault.z);
        assertEquals(StructureDiagnostic.FaultKind.MISSING, fault.kind);
    }

    @Test
    public void clippedRowsAcrossAxesReportAllFaultsInOrder() {
        SlicedScanSession scan = box(BlockMatcher.of(stone).or(BlockMatcher.wildcard(Blocks.WOOL)), true);
        world.put(-7, 31, -2, Blocks.AIR.getDefaultState());
        world.put(9, 31, -2, Blocks.AIR.getDefaultState());
        world.put(-6, 31, -2, Blocks.WOOL.getStateFromMeta(8));
        world.put(-1, 31, -2, Blocks.STONE.getStateFromMeta(1));
        world.put(0, 31, -2, Blocks.IRON_BLOCK.getDefaultState());
        world.put(-6, 32, 0, Blocks.AIR.getDefaultState());
        world.put(8, 33, 2, Blocks.AIR.getDefaultState());
        for (int i = 0; i < 22; i++) {
            assertEquals(10, advance(scan, 10));
            assertFalse(scan.complete());
        }
        assertEquals(5, advance(scan, 10));
        assertTrue(scan.complete());
        StructureDiagnostic d = scan.diagnostic();
        assertEquals(4, d.totalFaults);
        assertEquals(-1, d.faults.get(0).x);
        assertEquals(StructureDiagnostic.FaultKind.WRONG_STATE, d.faults.get(0).kind);
        assertEquals(0, d.faults.get(1).x);
        assertEquals(StructureDiagnostic.FaultKind.WRONG_BLOCK, d.faults.get(1).kind);
        assertEquals(32, d.faults.get(2).y);
        assertEquals(2, d.faults.get(3).z);
        assertEquals(8, d.faults.get(3).x);
    }

    @Test
    public void suspendedScanDoesNotReadMissingColumn() {
        SlicedScanSession scan = box(BlockMatcher.of(stone), false);
        assertEquals(75, advance(scan, 75));
        world.chunks.remove(ChunkPos.asLong(0, 0));
        assertEquals(0, advance(scan, 75));
        assertTrue(scan.missingChunk());
        assertEquals(WorldStructureIndex.packChunk(0, 0), scan.missingKey());
        assertFalse(scan.complete());
    }

    @Test
    public void sparseMixedStatesPreserveRanksAndIgnoreHoles() {
        StructureBlueprint.Builder builder = StructureBlueprint.builder();
        for (int z = 0; z < 6; z++) {
            for (int x = 1; x < 16; x += 2) {
                IBlockState state = (x & 2) == 0 ? stone : Blocks.IRON_BLOCK.getDefaultState();
                builder.place(x, 0, z, BlockMatcher.of(state));
                world.put(x - 7, 31, z - 2, state);
            }
        }
        SlicedScanSession scan = session(builder, false);
        assertEquals(19, advance(scan, 19));
        assertEquals(29, advance(scan, 30));
        assertTrue(scan.complete());
        assertFalse(scan.failed());
        assertTrue(world.lookups <= 8);
    }

    @Test
    public void customRuleIsStillEvaluatedPerCell() {
        AtomicInteger calls = new AtomicInteger();
        SlicedScanSession scan = box(
                BlockMatcher.of(stone).withPredicate("per-cell", (state, nbt) -> calls.incrementAndGet() != 16), false);
        assertEquals(16, advance(scan, 225));
        assertEquals(16, calls.get());
        assertEquals(-6, scan.diagnostic().faults.get(0).x);
        assertEquals(-1, scan.diagnostic().faults.get(0).z);
    }

    @Test
    public void denseTimeSliceStopsWithinALayerAndResumesAtTheNextCell() {
        StructureBlueprint.Builder b = StructureBlueprint.builder();
        for (int z = 0; z < 12; z++) {
            for (int x = 1; x < 16; x++) {
                b.place(x, 0, z, BlockMatcher.of(stone));
                world.put(x - 7, 31, z - 2, stone);
            }
        }
        SlicedScanSession scan = session(b, false);
        AtomicInteger samples = new AtomicInteger();
        ScanBudget budget = new ScanBudget(1000, () -> samples.incrementAndGet() <= 2 ? 0L : 3_000_000L);
        scan.advance(access, budget);
        assertEquals(75, budget.used());
        assertFalse(scan.complete());
        world.put(-6, 31, 3, Blocks.AIR.getDefaultState());
        assertEquals(1, advance(scan, 1000));
        assertTrue(scan.complete());
        assertEquals(3, scan.diagnostic().faults.get(0).z);
    }

    @Test
    public void widerPalettesCacheBySectionAndMatcherAndReopenAfterYield() {
        for (int bits = 5; bits <= 8; bits++) {
            LoadedChunkWorld loaded = new LoadedChunkWorld();
            int entries = 1 << (bits - 1);
            int n = 0;
            for (net.minecraft.block.Block block : net.minecraft.block.Block.REGISTRY) {
                for (IBlockState state : block.getBlockState().getValidStates()) {
                    loaded.put(n & 15, 24 + (n >> 8), (n >> 4) & 15, state);
                    n++;
                    if (n >= entries + 8) break;
                }
                if (n >= entries + 8) break;
            }
            StructureBlueprint.Builder b = StructureBlueprint.builder();
            for (int x = 1; x <= 15; x++) {
                b.place(x, 0, 0, BlockMatcher.of(x == 8 ? Blocks.GOLD_BLOCK.getDefaultState() : stone));
                loaded.put(x, 16, 0, stone);
            }
            Chunk chunk = loaded.chunks.get(ChunkPos.asLong(0, 0));
            assertEquals(
                    1 << bits,
                    com.shiver.mmceu.core.PackedBlockSection.open(chunk, 1).capacity());
            CompiledStructure layout = CompiledStructure.compile(b.build(), EnumFacing.NORTH);
            SlicedScanSession scan = new SlicedScanSession(
                    new WorldStructureIndexAndValidatorTest.Host(layout, 0, 16, 0, StructureState.UNFORMED), true);
            WorldStructureAccess view = new WorldStructureAccess(loaded);
            scan.advance(view, new ScanBudget(10, () -> 0L));
            loaded.put(13, 16, 0, Blocks.AIR.getDefaultState());
            scan.advance(view, new ScanBudget(10, () -> 0L));
            assertTrue(scan.complete());
            assertEquals(2, scan.diagnostic().totalFaults);
            assertEquals(8, scan.diagnostic().faults.get(0).x);
            assertEquals(13, scan.diagnostic().faults.get(1).x);
        }
    }

    @Test
    public void sparseTimeChecksAreBatchedAndKeepTheExactQuota() {
        StructureBlueprint.Builder b = StructureBlueprint.builder();
        for (int z = 0; z < 16; z++) {
            for (int x = 1; x < 16; x += 2) {
                b.place(x, 0, z, BlockMatcher.of(stone));
                world.put(x - 7, 31, z - 2, stone);
            }
        }
        SlicedScanSession scan = session(b, false);
        AtomicInteger samples = new AtomicInteger();
        ScanBudget budget = new ScanBudget(113, samples::incrementAndGet);
        scan.advance(access, budget);
        assertEquals(113, budget.used());
        assertTrue(samples.get() <= 3);
        assertFalse(scan.complete());
        assertEquals(15, advance(scan, 32));
        assertTrue(scan.complete());
        assertFalse(scan.failed());
    }

    private static final class BenignChunkSubclass extends Chunk {
        BenignChunkSubclass(net.minecraft.world.World world, int x, int z) {
            super(world, x, z);
        }
    }

    private static final class OverridingChunkSubclass extends Chunk {
        OverridingChunkSubclass(net.minecraft.world.World world, int x, int z) {
            super(world, x, z);
        }

        @Override
        public IBlockState getBlockState(int x, int y, int z) {
            return Blocks.DIAMOND_BLOCK.getDefaultState();
        }
    }

    @Test
    public void packedSectionSupportsBenignChunkSubclassesAndRejectsOverridingOnes() {
        BenignChunkSubclass benign = new BenignChunkSubclass(world, 0, 0);
        benign.setBlockState(new net.minecraft.util.math.BlockPos(1, 16, 1), stone);
        assertNotNull(com.shiver.mmceu.core.PackedBlockSection.open(benign, 1));

        OverridingChunkSubclass overriding = new OverridingChunkSubclass(world, 0, 0);
        overriding.setBlockState(new net.minecraft.util.math.BlockPos(1, 16, 1), stone);
        assertNull(com.shiver.mmceu.core.PackedBlockSection.open(overriding, 1));

        com.shiver.mmceu.core.PackedBlockSection reusable = new com.shiver.mmceu.core.PackedBlockSection();
        assertTrue(reusable.bind(benign, 1));
        assertSame(
                stone,
                reusable.state(
                        reusable.idAt(com.shiver.mmceu.structure.compiled.StructureSection.localIndex(1, 16, 1))));
        assertFalse(reusable.bind(overriding, 1));
    }

    @Test
    public void sectionViewCachesMultipleMatchersAlternatingOnSameBlockId() {
        LoadedChunkWorld loaded = new LoadedChunkWorld();
        int n = 0;
        for (net.minecraft.block.Block block : net.minecraft.block.Block.REGISTRY) {
            for (IBlockState state : block.getBlockState().getValidStates()) {
                loaded.put(n & 15, 24 + (n >> 8), (n >> 4) & 15, state);
                if (++n >= 20) break;
            }
            if (n >= 20) break;
        }
        BlockMatcher m1 = BlockMatcher.of(stone).or(BlockMatcher.of(Blocks.GOLD_BLOCK.getDefaultState()));
        BlockMatcher m2 = BlockMatcher.of(stone).or(BlockMatcher.of(Blocks.IRON_BLOCK.getDefaultState()));
        StructureBlueprint.Builder b = StructureBlueprint.builder();
        for (int x = 1; x <= 14; x++) {
            b.place(x, 0, 0, (x & 1) == 0 ? m1 : m2);
            loaded.put(x, 16, 0, stone);
        }
        CompiledStructure layout = CompiledStructure.compile(b.build(), EnumFacing.NORTH);
        SlicedScanSession scan = new SlicedScanSession(
                new WorldStructureIndexAndValidatorTest.Host(layout, 0, 16, 0, StructureState.UNFORMED), false);
        scan.advance(new WorldStructureAccess(loaded), new ScanBudget(64, () -> 0L));
        assertTrue(scan.complete());
        assertFalse(scan.failed());
    }
}
