package com.shiver.mmceu.recipe;

import static com.shiver.mmceu.api.hatch.HatchRole.*;
import static com.shiver.mmceu.compat.multichunk.CompatResourceTypes.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.recipe.ConditionContext;
import com.shiver.mmceu.api.resource.ResourceLedgerView;
import com.shiver.mmceu.api.resource.TransactionLog;
import com.shiver.mmceu.compat.crafttweaker.builder.MagicPrimer;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipeBuilder;
import com.shiver.mmceu.compat.crafttweaker.builder.RecipePrimer;
import com.shiver.mmceu.compat.magic.astralsorcery.AstralSorceryPlugin;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightResourceType;
import com.shiver.mmceu.compat.magic.astralsorcery.StarlightTier;
import com.shiver.mmceu.compat.multichunk.ChunkRangeReader;
import com.shiver.mmceu.compat.multichunk.MultiChunkResourceType;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.resource.BaseLedger;
import com.shiver.mmceu.hatch.resource.EnvironmentRequirementStack;
import com.shiver.mmceu.hatch.resource.EnvironmentResourceType;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ModifierLedger;
import java.util.Arrays;
import java.util.List;
import net.minecraft.init.Bootstrap;
import org.junit.BeforeClass;
import org.junit.Test;

public class CompatResourceExecutionTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static final class Chunks implements MultiChunkResourceType.Backend {
        private final double[] values = new double[33 * 33];
        private int writes;
        private int centerX;
        private double acceptance = Double.MAX_VALUE;

        private static int index(int x, int z) {
            return (x + 16) * 33 + z + 16;
        }

        public Object worldKey() {
            return this;
        }

        public int centerChunkX() {
            return centerX;
        }

        public int centerChunkZ() {
            return 0;
        }

        public Iterable<String> variants() {
            return List.of("", "default", "corrosive");
        }

        public double readChunk(int x, int z, String variant) {
            return values[index(x, z)];
        }

        public double addChunk(int x, int z, String variant, double amount, double max) {
            writes++;
            int i = index(x, z);
            double accepted = Math.min(amount, Math.max(0, Math.min(acceptance, max) - values[i]));
            values[i] += accepted;
            return accepted;
        }

        public double drainChunk(int x, int z, String variant, double amount) {
            int i = index(x, z);
            double taken = Math.min(values[i], amount);
            values[i] -= taken;
            return taken;
        }

        MultiChunkResourceType.SnapshotBuffer buffer(MultiChunkResourceType type, int range) {
            MultiChunkResourceType.SnapshotBuffer buffer = new MultiChunkResourceType.SnapshotBuffer(type);
            buffer.attach(this);
            buffer.ensureRange(range);
            buffer.refresh();
            return buffer;
        }
    }

    private static RecipePrimer primer() {
        return RecipeBuilder.newBuilder("compat_resources", "mmceu:test", 10);
    }

    private static ParallelRecipeSolver.Match solve(
            RecipePrimer p, ResourceTypeRegistry types, RecipeInventory inv, boolean ignoreOverflow) {
        RecipeQuery query = new RecipeQuery(
                inv,
                0,
                0,
                new ModifierLedger(types.size(), () -> {}).resolved(),
                1,
                ignoreOverflow,
                ConditionContext.EMPTY);
        return new ParallelRecipeSolver().solve(p.definition().compile(types), query);
    }

    private static double radiationOutput(boolean ignoreOverflow) {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(RADIATION);
        Chunks world = new Chunks();
        RecipePrimer p = primer();
        MagicPrimer.addRadiationOutput(p, 1, 250);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(RADIATION, OUTPUT, "", 0, world.buffer(RADIATION, 1))
                .build();
        RecipeExecution run = solve(p, types, inv, ignoreOverflow).execution();
        assertTrue(run.start());
        assertTrue(run.finish(inv));
        return Arrays.stream(world.values).sum();
    }

    @Test
    public void radiationOutputWithoutOverflowFlag() {
        assertEquals(250.0, radiationOutput(false), 0.0);
    }

    @Test
    public void ignoringOverflowPreservesRadiationWhenSpaceIsAvailable() {
        assertEquals(250.0, radiationOutput(true), 0.0);
    }

    @Test
    public void competingOptionalOutputsDoNotCloseTheParentTransaction() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(VIS);
        Chunks world = new Chunks();
        RecipePrimer p = primer();
        MagicPrimer.addVisOutput(p, 60f, 0, 100);
        MagicPrimer.addVisOutput(p, 60f, 0, 101);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(VIS, OUTPUT, "", 0, world.buffer(VIS, 0))
                .build();
        RecipeExecution run = solve(p, types, inv, true).execution();
        assertTrue(run.start());
        assertTrue(run.finish(inv));
        double delivered = world.values[Chunks.index(0, 0)];
        assertEquals(101, delivered, 0);
    }

    @Test
    public void overlappingHatchesCannotSpendTheSameVisTwiceDuringSearch() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(VIS);
        Chunks world = new Chunks();
        world.values[Chunks.index(0, 0)] = 50;
        RecipePrimer p = primer();
        MagicPrimer.addVisInput(p, 30f, 0);
        MagicPrimer.addVisInput(p, 30f, 1);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(VIS, INPUT, "", 0, world.buffer(VIS, 1))
                .add(VIS, INPUT, "", 0, world.buffer(VIS, 1))
                .build();
        assertNull(solve(p, types, inv, false));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void starlightSnapshotIsDetached() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        StarlightResourceType type = StarlightResourceType.INSTANCE;
        types.register(type);
        AstralSorceryPlugin.StarlightBehavior hatch = new AstralSorceryPlugin.StarlightBehavior(StarlightTier.BASIC);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(type, INPUT, "", 0, hatch)
                .build();
        inv.refresh();
        ResourceLedgerView<String, StarlightResourceType.Cost> frozen = inv.snapshot(1)[0][0];
        StarlightResourceType.Cost cost = type.cost(100, null);
        assertEquals(0, type.computeMaxInputParallel(cost, 1, frozen));
        hatch.receiveStarlight(null, 1.0);
        assertTrue(hatch.starlightStored() >= 100);
        inv.refresh();
        assertEquals(1, type.computeMaxInputParallel(cost, 1, inv.snapshot(1)[0][0]));
        assertEquals(0, type.computeMaxInputParallel(cost, 1, frozen));
    }

    private static final class Sensor implements EnvironmentResourceType.Handler {
        long time;

        public int dimension() {
            return 0;
        }

        public String biomeRegistryName() {
            return "minecraft:plains";
        }

        public int altitude() {
            return 64;
        }

        public long worldTime() {
            return time;
        }

        public boolean isDaytime() {
            return true;
        }

        public int moonPhase() {
            return 0;
        }

        public boolean isRaining() {
            return false;
        }

        public boolean isThundering() {
            return false;
        }

        public boolean canSnowAt() {
            return false;
        }

        public long getRevision() {
            return time;
        }

        public void setChangeListener(Runnable cb) {}
    }

    @Test
    @SuppressWarnings("unchecked")
    public void environmentSnapshotIsDetached() {
        EnvironmentResourceType type = new EnvironmentResourceType();
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(type);
        Sensor sensor = new Sensor();
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(type, INPUT, "", 0, sensor)
                .build();
        inv.refresh();
        ResourceLedgerView<String, EnvironmentRequirementStack> frozen = inv.snapshot(1)[0][0];
        EnvironmentRequirementStack cost = EnvironmentRequirementStack.time(100, 200);
        assertEquals(0, type.computeMaxInputParallel(cost, 1, frozen));
        sensor.time = 150;
        inv.refresh();
        assertEquals(1, type.computeMaxInputParallel(cost, 1, inv.snapshot(1)[0][0]));
        assertEquals(0, type.computeMaxInputParallel(cost, 1, frozen));
    }

    @Test
    public void willEqualizesWithOneWritePerChunk() {
        for (int r : new int[] {1, 4, 8, 16}) {
            Chunks world = new Chunks();
            int count = 0;
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) world.values[Chunks.index(x, z)] = count++ / 2048.0;
            }
            double before = Arrays.stream(world.values).sum();
            TransactionLog tx = new TransactionLog();
            assertTrue(
                    WILL.reserveOutput(WILL.cost("default", count, r, 0, 100), 1, List.of(world.buffer(WILL, r)), tx));
            tx.commit();
            assertEquals(before + count, Arrays.stream(world.values).sum(), 1e-6);
            assertEquals(count, world.writes);
            double level = (before + count) / count;
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) assertEquals(level, world.values[Chunks.index(x, z)], 1e-9);
            }
        }
    }

    @Test
    public void radiationRoomIsBoundedForColdAndWarmHatches() {
        Chunks world = new Chunks();
        var out = world.buffer(RADIATION, 0);
        var cost = RADIATION.cost("", 250, 1, 0, Double.MAX_VALUE);
        assertEquals(12, RADIATION.computeMaxOutputParallel(cost, 12, List.of(out)));
        assertTrue(out.needsRangeExpansion());
        out.refresh();
        assertEquals(Double.MAX_VALUE, out.sampledOutputRoom(cost), 0);
        assertEquals(12, RADIATION.computeMaxOutputParallel(cost, 12, List.of(out)));
        assertEquals(12, RADIATION.computeMaxOutputParallel(List.of(cost), 12, List.of(out)));
        assertEquals(0, world.writes);
    }

    @Test
    public void triggeredOptionalOutputsUseRemainingSpaceAndSkipAFullHatch() {
        ResourceTypeRegistry types = new ResourceTypeRegistry();
        types.register(VIS);
        Chunks world = new Chunks();
        RecipePrimer p = primer();
        MagicPrimer.addVisOutput(p, 60f, 0, 100).setTriggerTime(3);
        MagicPrimer.addVisOutput(p, 60f, 0, 101).setTriggerTime(3).setIgnoreOutputCheck(true);
        MagicPrimer.addVisOutput(p, 60f, 0, 90).setTriggerTime(3).setIgnoreOutputCheck(true);
        RecipeInventory inv = new RecipeInventory.Builder(types)
                .add(VIS, OUTPUT, "", 0, world.buffer(VIS, 0))
                .build();
        RecipeExecution run = solve(p, types, inv, false).execution();
        assertTrue(run.start());
        assertEquals(BlockingReason.NONE, run.executeTriggers(inv, 3));
        assertEquals(101, world.values[Chunks.index(0, 0)], 0);
        assertEquals(2, world.writes);
        assertTrue(run.finish(inv));
    }

    @Test
    public void mandatoryRejectionRollsBackButOptionalRejectionKeepsActualDelivery() {
        Chunks world = new Chunks();
        var handlers = List.of(world.buffer(VIS, 0));
        var cost = VIS.cost("", 60, 0, 0, 100);
        TransactionLog tx = new TransactionLog();
        assertTrue(VIS.reserveOutput(cost, 1, handlers, tx));
        assertFalse(VIS.reserveOutput(cost, 1, handlers, tx));
        assertEquals(0, world.writes);
        tx.clear();
        world.acceptance = 25;
        assertTrue(VIS.reserveOutput(cost, 1, handlers, tx));
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertEquals(0, world.values[Chunks.index(0, 0)], 0);
        tx.clear();
        assertTrue(VIS.reserveAvailableOutput(cost, 1, handlers, tx));
        tx.commit();
        assertEquals(25, world.values[Chunks.index(0, 0)], 0);
    }

    @Test
    public void optionalOutputChoosesBestHatchWithoutStagingOtherCandidates() {
        Chunks a = new Chunks();
        Chunks b = new Chunks();
        a.values[Chunks.index(0, 0)] = 90;
        b.values[Chunks.index(0, 0)] = 70;
        TransactionLog tx = new TransactionLog();
        var handlers = List.of(a.buffer(VIS, 0), b.buffer(VIS, 0));
        assertTrue(VIS.reserveAvailableOutput(VIS.cost("", 60, 0, 0, 100), 1, handlers, tx));
        tx.commit();
        assertEquals(0, a.writes);
        assertEquals(100, b.values[Chunks.index(0, 0)], 0);
    }

    @Test
    public void sharedHatchesUseAbsoluteChunksAndResidualCopiesAreIndependent() {
        Chunks world = new Chunks();
        world.values[Chunks.index(0, 0)] = 50;
        var local = (BaseLedger<String, MultiChunkResourceType.Cost>) VIS.createLedgerView();
        var shared = (BaseLedger<String, MultiChunkResourceType.Cost>) VIS.createLedgerView();
        VIS.accumulateIntoLedger(world.buffer(VIS, 1), local);
        world.centerX = 1;
        VIS.accumulateIntoLedger(world.buffer(VIS, 1), shared);
        local.shareInputs(shared);
        var remaining = VIS.createLedgerView();
        local.copyResidualsTo(remaining);
        assertTrue(remaining.tryDeduct(VIS.cost("", 30, 0, 0, 100), 1));
        var copy = VIS.createLedgerView();
        remaining.copyResidualsTo(copy);
        assertFalse(copy.tryDeduct(VIS.cost("", 21, 1, 0, 100), 1));
        assertTrue(copy.tryDeduct(VIS.cost("", 20, 1, 0, 100), 1));
        assertEquals(0, copy.available(""));
        assertEquals(20, remaining.available(""));
        assertEquals(50, local.available(""));
        assertEquals(50, shared.available(""));
        local.copyResidualsTo(copy);
        assertEquals(50, copy.available(""));
    }

    @Test
    public void separateWorldsAndVariantsHaveIndependentBalancesAndLinesMustFitOneHatch() {
        Chunks a = new Chunks();
        Chunks b = new Chunks();
        a.values[Chunks.index(0, 0)] = 30;
        b.values[Chunks.index(0, 0)] = 30;
        var remaining = WILL.createLedgerView();
        WILL.accumulateIntoLedger(a.buffer(WILL, 0), remaining);
        WILL.accumulateIntoLedger(b.buffer(WILL, 0), remaining);
        var raw = WILL.cost("raw", 30, 0, 0, 100);
        assertFalse(remaining.tryDeduct(raw, 2));
        assertTrue(remaining.tryDeduct(raw, 1));
        assertTrue(remaining.tryDeduct(raw, 1));
        assertFalse(remaining.tryDeduct(raw, 1));
        assertTrue(remaining.tryDeduct(WILL.cost("corrosive", 30, 0, 0, 100), 1));
    }

    @Test
    public void willRaisesOnlyLowestPrefixAndRestoresItAfterLaterFailure() {
        Chunks world = new Chunks();
        Arrays.fill(world.values, 100);
        world.values[Chunks.index(-1, 0)] = 0;
        world.values[Chunks.index(0, 0)] = 10;
        world.values[Chunks.index(1, 0)] = 40;
        double[] before = world.values.clone();
        var buffer = world.buffer(WILL, 1);
        TransactionLog tx = new TransactionLog();
        assertTrue(WILL.reserveOutput(WILL.cost("default", 30, 1, 0, 100), 1, List.of(buffer), tx));
        tx.record(new TransactionLog.Action() {
            public void commit() {
                assertEquals(20, world.values[Chunks.index(-1, 0)], 0);
                assertEquals(20, world.values[Chunks.index(0, 0)], 0);
                assertEquals(40, world.values[Chunks.index(1, 0)], 0);
                assertEquals(2, world.writes);
                throw new TransactionLog.TransferRejected("Later output failed");
            }

            public void rollback() {}
        });
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertArrayEquals(before, world.values, 0);
        assertEquals(0, buffer.snapshot().valueAt(ChunkRangeReader.pack(-1, 0), "default"), 0);
    }
}
