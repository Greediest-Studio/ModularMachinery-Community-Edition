package com.shiver.mmceu.benchmark;

import static com.shiver.mmceu.api.structure.StructureState.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.core.diagnostics.RollingMicrosWindow;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.validation.IncrementalStructureValidator;
import com.shiver.mmceu.structure.validation.WorldStructureIndex;
import com.shiver.mmceu.structure.validation.WorldStructureIndexAndValidatorTest.Host;
import java.util.Locale;
import java.util.Random;
import net.minecraft.block.BlockStone;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

public class GiantStructureValidationTest {
    private static final int X = 7, Y = 13, Z = -5, EDGE = 160, QUOTA = 2048;
    private static final int AIR = 0, STONE = 1, VARIANT = 2, HATCH = 3;
    private static final int SEED = 0x2b160;
    private static volatile int observed;

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static final class GiantWorld implements StructureAccess {
        final byte[] blocks = new byte[EDGE * EDGE * EDGE];
        final IBlockState[] states = {
            Blocks.AIR.getDefaultState(),
            Blocks.STONE.getDefaultState(),
            Blocks.STONE.getDefaultState().withProperty(BlockStone.VARIANT, BlockStone.EnumType.GRANITE),
            Blocks.HOPPER.getDefaultState()
        };
        final CompiledStructure structure;
        int reads, chunkChecks;

        GiantWorld() {
            StructureBlueprint.Builder b = StructureBlueprint.builder();
            BlockMatcher shell = BlockMatcher.of(states[STONE], states[VARIANT]);
            BlockMatcher port = BlockMatcher.wildcard(Blocks.HOPPER);
            for (int y = 0; y < EDGE; y++) {
                for (int z = 0; z < EDGE; z++) {
                    for (int x = 0; x < EDGE; x++) {
                        if ((x | y | z) == 0) {
                            continue;
                        }
                        boolean frame = (x & 15) == 8 && (z & 15) == 8;
                        if (frame && y == 0) {
                            b.slot(x, y, z, port, FunctionalSlotKind.HATCH);
                            blocks[at(x, y, z)] = HATCH;
                        } else if (frame || x == 0 || y == 0 || z == 0 || x == 159 || y == 159 || z == 159) {
                            b.place(x, y, z, shell);
                            blocks[at(x, y, z)] = STONE;
                        }
                    }
                }
            }
            structure = CompiledStructure.compile(b.build(), EnumFacing.NORTH);
        }

        static int at(int x, int y, int z) {
            return (y * EDGE + z) * EDGE + x;
        }

        @Override
        public boolean isChunkLoaded(int cx, int cz) {
            chunkChecks++;
            return true;
        }

        @Override
        public IBlockState getBlockState(int x, int y, int z) {
            reads++;
            return states[blocks[at((x - X) % 192, y - Y, z - Z)]];
        }

        @Override
        public NBTTagCompound getTileNbt(int x, int y, int z) {
            throw new AssertionError("NBT read");
        }

        @Override
        public Object getTileEntity(int x, int y, int z) {
            throw new AssertionError("Tile read");
        }
    }

    @Test
    public void firstFormationAndEventLatency() {
        GiantWorld world = new GiantWorld();
        WorldStructureIndex index = new WorldStructureIndex();
        IncrementalStructureValidator validator = new IncrementalStructureValidator(index, QUOTA);
        Host host = new Host(world.structure, X, Y, Z, UNFORMED);
        index.register(host);
        assertEquals(167487, world.structure.totalBlockCount);
        assertEquals(1000, world.structure.sectionCount());
        assertEquals(121, index.chunkCount());
        assertSame(host, index.getAtBlock(X + 159, Y + 159, Z + 159)[0]);
        WorldStructureIndex warmIndex = new WorldStructureIndex();
        IncrementalStructureValidator warmValidator = new IncrementalStructureValidator(warmIndex, QUOTA);
        Host warmHost = new Host(world.structure, X, Y, Z, UNFORMED);
        warmIndex.register(warmHost);
        for (int round = 0; round < 12; round++) {
            warmValidator.requestRefresh(warmHost, false);
            while (warmIndex.pendingCount() > 0) {
                warmValidator.tick(world);
            }
        }
        warmIndex.clear();
        world.reads = 0;
        RollingMicrosWindow frames = new RollingMicrosWindow(128);
        int total = 0;
        while (host.structureState() != FORMED) {
            long start = System.nanoTime();
            int cells = validator.tick(world);
            frames.recordNanos(System.nanoTime() - start);
            assertTrue(cells > 0 && cells <= QUOTA);
            total += cells;
            assertTrue(total <= world.structure.totalBlockCount);
        }
        assertEquals(world.structure.totalBlockCount, total);
        assertEquals(total, world.reads);
        assertEquals(1, host.formed);
        RollingMicrosWindow.Snapshot scan = frames.snapshot();
        assertEquals(82, scan.count);
        System.out.printf(
                Locale.ROOT,
                "160^3 origin=(7,13,-5) cells=%d sections=%d frames=%d quota=%d "
                        + "P50=%.6f P95=%.6f P99=%.6f avg=%.6f max=%.6f ms/tick%n",
                total,
                index.sectionCount(),
                scan.count,
                QUOTA,
                scan.p50Micros / 1000,
                scan.p95Micros / 1000,
                scan.p99Micros / 1000,
                scan.avgMicros / 1000,
                scan.maxMicros / 1000);
        assertTrue("P99 us " + scan.p99Micros, scan.p99Micros < 500);
        assertTrue("Average us " + scan.avgMicros, scan.avgMicros < 500);

        Host[] hosts = new Host[35];
        hosts[0] = host;
        for (int i = 1; i < hosts.length; i++) {
            hosts[i] = new Host(world.structure, X + i * 192, Y, Z, FORMED);
            index.register(hosts[i]);
        }
        Random random = new Random(SEED);
        for (int round = 0; round < 40; round++) {
            burst(validator, world, hosts, random);
            for (Host h : hosts) {
                if (h.structureState() != FORMED) {
                    h.onStructureFormed(h.active);
                }
            }
        }
        index.clear();
        for (Host h : hosts) {
            index.register(h);
        }
        assertEquals(0, index.pendingCount());
        RollingMicrosWindow[] samples = burst(validator, world, hosts, random);
        assertEquals(34, index.pendingCount());
        report("unrelated (500 outside, 500 holes)", samples[0].snapshot());
        report("members (34 breaks, 33 variants, 33 hatches)", samples[1].snapshot());
        report("combined", samples[2].snapshot());
        report("break", samples[3].snapshot());
        report("variant", samples[4].snapshot());
        report("hatch", samples[5].snapshot());
        assertTrue("Member P99 us " + samples[1].snapshot().p99Micros, samples[1].snapshot().p99Micros < 10);
        assertTrue("Miss P99 us " + samples[0].snapshot().p99Micros, samples[0].snapshot().p99Micros < 10);
        assertTrue(samples[2].snapshot().p99Micros < 10);
        for (int i = 1; i < hosts.length; i++) {
            index.unregister(hosts[i]);
        }

        int[] positions = new int[8192];
        for (int i = 0; i < positions.length; i++) {
            positions[i] = X + 256 + random.nextInt(65536);
        }
        for (int round = 0; round < 16; round++) {
            observed = misses(index, positions);
        }
        long start = System.nanoTime();
        int hits = 0;
        for (int round = 0; round < 128; round++) {
            hits += misses(index, positions);
        }
        double ns = (System.nanoTime() - start) / (128.0 * positions.length);
        assertEquals(0, hits);
        System.out.printf(Locale.ROOT, "index misses n=%d avg=%.3f ns%n", 128 * positions.length, ns);
        assertTrue("Index miss ns " + ns, ns < 20);
    }

    private static RollingMicrosWindow[] burst(
            IncrementalStructureValidator validator, GiantWorld world, Host[] hosts, Random random) {
        RollingMicrosWindow[] results = {
            new RollingMicrosWindow(1000),
            new RollingMicrosWindow(100),
            new RollingMicrosWindow(1100),
            new RollingMicrosWindow(34),
            new RollingMicrosWindow(33),
            new RollingMicrosWindow(33)
        };
        int machine = 0;
        for (int i = 0; i < 1100; i++) {
            int kind = i < 500 ? -2 : i < 1000 ? -1 : (i - 1000) % 3;
            Host host = hosts[machine];
            int x, y, z;
            if (kind < 0) {
                x = kind == -2 ? -256 - random.nextInt(2048) : 1 + random.nextInt(158);
                y = 1 + random.nextInt(158);
                z = 1 + random.nextInt(158);
                if (kind == -1 && (x & 15) == 8 && (z & 15) == 8) {
                    x++;
                }
            } else if (kind == 2) {
                x = 8 + 16 * random.nextInt(10);
                y = 0;
                z = 8 + 16 * random.nextInt(10);
            } else {
                x = random.nextInt(EDGE);
                y = 159;
                z = random.nextInt(EDGE);
            }
            int cell = kind == -2 ? -1 : GiantWorld.at(x, y, z);
            byte before = cell < 0 ? 0 : world.blocks[cell];
            if (cell >= 0) {
                world.blocks[cell] = (byte) (kind == 0 ? AIR : kind == 2 ? HATCH : VARIANT);
            }
            int reads = world.reads, broken = host.broken, changed = host.changed;
            int wx = host.originX() + x, wy = Y + y, wz = Z + z;
            long start = System.nanoTime();
            validator.onBlockChanged(world, wx, wy, wz);
            long elapsed = System.nanoTime() - start;
            results[kind < 0 ? 0 : 1].recordNanos(elapsed);
            results[2].recordNanos(elapsed);
            if (kind >= 0) {
                results[3 + kind].recordNanos(elapsed);
            }
            if (cell >= 0) {
                world.blocks[cell] = before;
            }
            assertEquals(reads + (kind < 0 ? 0 : 1), world.reads);
            assertEquals(kind == 0 ? UNFORMED : FORMED, host.structureState());
            assertEquals(broken + (kind == 0 ? 1 : 0), host.broken);
            assertEquals(changed + (kind == 2 ? 1 : 0), host.changed);
            if (kind == 0) {
                StructureDiagnostic.Fault fault = host.diagnostic.faults.get(0);
                assertEquals(StructureDiagnostic.FaultKind.MISSING, fault.kind);
                assertEquals(wx, fault.x);
                assertEquals(wy, fault.y);
                assertEquals(wz, fault.z);
                machine++;
            } else if (kind == 2) {
                assertEquals(FunctionalSlotKind.HATCH, host.lastSlot.kind);
                assertEquals(wx, host.lastX);
                assertEquals(wy, host.lastY);
                assertEquals(wz, host.lastZ);
            }
        }
        return results;
    }

    private static int misses(WorldStructureIndex index, int[] positions) {
        int hits = 0;
        for (int x : positions) {
            if (index.getAtBlock(x, Y, Z) != null) {
                hits++;
            }
        }
        return hits;
    }

    private static void report(String name, RollingMicrosWindow.Snapshot s) {
        System.out.printf(
                Locale.ROOT,
                "%s %d/%d P50=%.3f P95=%.3f P99=%.3f avg=%.3f max=%.3f us%n",
                name,
                s.count,
                s.count,
                s.p50Micros,
                s.p95Micros,
                s.p99Micros,
                s.avgMicros,
                s.maxMicros);
    }

    @Test
    public void idleFleetDoesNotPollHostsOrWorld() {
        GiantWorld world = new GiantWorld();
        WorldStructureIndex index = new WorldStructureIndex();
        IncrementalStructureValidator validator = new IncrementalStructureValidator(index);
        for (int i = 0; i < 500; i++) {
            index.register(new Host(world.structure, X + i * 192, Y, Z, FORMED));
        }
        assertEquals(500, index.size());
        assertEquals(0, index.pendingCount());
        int checks = 0;
        long start = System.nanoTime();
        for (int tick = 0; tick < 10000; tick++) {
            checks += validator.tick(world);
        }
        long elapsed = System.nanoTime() - start;
        assertEquals(0, checks);
        assertEquals(0, world.reads);
        assertEquals(0, world.chunkChecks);
        System.out.printf(
                Locale.ROOT,
                "500 formed, 10000 ticks, checks=%d reads=%d chunkChecks=%d idle=%.8f ms/tick%n",
                checks,
                world.reads,
                world.chunkChecks,
                elapsed / 1e10);
    }
}
