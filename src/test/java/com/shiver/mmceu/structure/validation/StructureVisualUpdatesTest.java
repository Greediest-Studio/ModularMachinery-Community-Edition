package com.shiver.mmceu.structure.validation;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.core.block.BlockCasing;
import com.shiver.mmceu.core.block.BlockStatedComponent;
import com.shiver.mmceu.core.block.TileCasing;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureVisualUpdates;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.Arrays;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class StructureVisualUpdatesTest {
    private static final int SIZE = 700;

    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static final class World implements StructureAccess {
        final IBlockState casing = new BlockCasing().getDefaultState();
        final BlockStatedComponent rotor = new BlockStatedComponent(new ResourceLocation("mmceu:sliced_rotor"), false);
        final IBlockState[] states = new IBlockState[SIZE];
        final TileCasing[] casings = new TileCasing[SIZE];
        int tiles, reads, writes, missing = -1;

        World() {
            Arrays.fill(states, rotor.getStateFromMeta(1));
            Arrays.setAll(casings, ignored -> new TileCasing());
        }

        public boolean isChunkLoaded(int x, int z) {
            return x != missing;
        }

        public IBlockState getBlockState(int x, int y, int z) {
            assertTrue(isChunkLoaded(x >> 4, z >> 4));
            reads++;
            return y == 0 ? casing : states[x - 1];
        }

        public void setComponentState(int x, int y, int z, IBlockState state) {
            writes++;
            states[x - 1] = state;
        }

        public NBTTagCompound getTileNbt(int x, int y, int z) {
            throw new AssertionError();
        }

        public Object getTileEntity(int x, int y, int z) {
            assertTrue(isChunkLoaded(x >> 4, z >> 4));
            tiles++;
            return casings[x - 1];
        }

        void finish(ControllerFixture fixture) {
            int ticks = 0;
            while (fixture.index.visuals().pendingCount() != 0) {
                int before = tiles + 4 * reads;
                fixture.validator.tick(this);
                assertTrue(tiles + 4 * reads - before <= 4096);
                assertTrue(++ticks < 100);
            }
        }
    }

    @Test
    public void formationAndRemovalShareABoundedQueueAndCleanupSurvivesDetach() {
        World world = new World();
        var layout = StructureBlueprint.builder();
        var casing = BlockMatcher.of(world.casing);
        var rotor = BlockMatcher.of(world.rotor.getDefaultState());
        for (int x = 1; x <= SIZE; x++) layout.place(x, 0, 0, casing).place(x, 1, 0, rotor);
        boolean reset = MMCEUConfig.current.server.resetCasingColorOnUnform;
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MMCEUConfig.current.server.resetCasingColorOnUnform = true;
            var def = new MachineDefinition(
                    f.definition.meta, layout.build(), f.definition.behavior, f.definition.visual);
            var tile = new TileController(def, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            for (int i = 0; i < 30 && tile.structure().structureState() != StructureState.FORMED; i++) {
                f.validator.tick(world);
            }
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            assertTrue(world.tiles + 4 * world.writes <= 4096);
            world.finish(f);
            assertEquals(SIZE, world.tiles);
            assertEquals(SIZE, world.writes);
            for (TileCasing cell : world.casings) assertEquals(def.visual.displayColor, cell.machineColor());

            world.casings[0].setManualColor(0x112233);
            tile.structure().resetCasingColorsIfFormed();
            tile.detach();
            assertTrue(world.tiles < SIZE * 2);
            world.finish(f);
            for (TileCasing cell : world.casings) assertEquals(TileCasing.UNDYED, cell.machineColor());
            assertEquals(0x112233, world.casings[0].color());
        } finally {
            MMCEUConfig.current.server.resetCasingColorOnUnform = reset;
        }
    }

    @Test
    public void latestWorkingStateWinsAcrossSlicesWithoutReadingUnloadedColumns() {
        World world = new World();
        var arm = DynamicPatternSpec.builder("rotors")
                .start(1, 1, 0)
                .step(1, 0, 0)
                .repeats(1, SIZE)
                .place(0, 0, 0, BlockMatcher.of(world.rotor.getDefaultState()))
                .build();
        var layout = CompiledStructure.compile(
                StructureBlueprint.builder().dynamic(arm).build(), EnumFacing.NORTH);
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            int[] repeats = {SIZE};
            var updates = f.index.visuals();
            layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, false);
            assertTrue(world.writes > 0 && world.writes < SIZE);
            layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, true);
            repeats[0] = 1;
            world.missing = 20;
            world.finish(f);
            for (IBlockState state : world.states) assertSame(world.rotor.getStateFromMeta(1), state);
            assertTrue(world.reads >= SIZE - 16);
            layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, new int[] {SIZE}, null, false);
            f.index.clear();
            assertEquals(0, updates.pendingCount());
        }
    }

    @Test
    public void cheapColorsShareTheWorldBudgetAndExpensiveWorkYieldsAfterOneCell() {
        var world = new World();
        var arm = DynamicPatternSpec.builder("colors")
                .start(1, 0, 0)
                .step(1, 0, 0)
                .repeats(1, 1000);
        var casing = BlockMatcher.of(world.casing);
        for (int z = 0; z < 100; z++) arm.place(0, 0, z, casing);
        var layout = CompiledStructure.compile(
                StructureBlueprint.builder().dynamic(arm.build()).build(), EnumFacing.NORTH);
        long[] time = {0};
        int[] samples = {0};
        var updates = new StructureVisualUpdates(() -> {
            samples[0]++;
            return time[0];
        });
        int[] counts = new int[2];
        for (int i = 0; i < 2; i++) {
            updates.submit(
                    layout,
                    world,
                    new BlockPos(0, i, 0),
                    new int[] {1000},
                    null,
                    false,
                    false,
                    (w, x, y, z) -> counts[y]++);
        }
        assertEquals(32, counts[0] + counts[1]);
        assertEquals(4096 - 32, updates.tick());
        assertTrue(Math.abs(counts[0] - counts[1]) <= 64);
        assertTrue(samples[0] < 400);
        int ticks = 1;
        while (updates.pendingCount() > 0) {
            assertTrue(updates.tick() <= 4096);
            assertTrue(++ticks <= 50);
        }
        assertArrayEquals(new int[] {100_000, 100_000}, counts);
        int[] expensive = {0};
        updates.submit(layout, world, BlockPos.ORIGIN, new int[] {3}, null, false, false, (w, x, y, z) -> {
            time[0] += 3_000_000L;
            expensive[0]++;
        });
        assertEquals(1, expensive[0]);
        assertEquals(0, updates.tick());
        assertEquals(1, updates.tick());
        assertEquals(1, updates.tick());
        assertEquals(3, expensive[0]);
    }

    @Test
    public void reversingAnInterruptedPassVisitsOnlyTheDirtyPrefixAndPreservesFurtherFlips() {
        var world = new World();
        var arm = DynamicPatternSpec.builder("rotors")
                .start(1, 1, 0)
                .step(1, 0, 0)
                .repeats(1, SIZE)
                .place(0, 0, 0, BlockMatcher.of(world.rotor.getDefaultState()))
                .build();
        var layout = CompiledStructure.compile(
                StructureBlueprint.builder().dynamic(arm).build(), EnumFacing.NORTH);
        long[] time = {0}, clockStep = {0};
        var updates = new StructureVisualUpdates(() -> time[0] += clockStep[0]);
        int[] repeats = {SIZE};
        layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, false);
        updates.tick();
        assertEquals(SIZE, world.reads);
        world.reads = 0;
        layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, true, true);
        int lit = world.reads;
        assertTrue(lit > 0 && lit < SIZE);
        layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, false, true);
        assertEquals(lit, updates.tick());
        assertEquals(2 * lit, world.reads);
        for (var state : world.states) assertSame(world.rotor.getDefaultState(), state);
        layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, true, true);
        layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, false, true);
        clockStep[0] = 3_000_000;
        assertEquals(1, updates.tick());
        assertSame(world.rotor.getDefaultState(), world.states[0]);
        assertSame(world.rotor.getStateFromMeta(1), world.states[1]);
        clockStep[0] = 0;
        layout.updateStatedComponents(updates, world, BlockPos.ORIGIN, repeats, null, true, true);
        updates.tick();
        for (var state : world.states) assertSame(world.rotor.getStateFromMeta(1), state);
        assertEquals(0, updates.pendingCount());
    }

    @Test
    public void oneTickRecipesAndRapidRedstoneChangesDoNotRestartTheRunningPass() throws Exception {
        var world = new World();
        Arrays.fill(world.states, world.rotor.getDefaultState());
        var layout = StructureBlueprint.builder();
        var rotor = BlockMatcher.of(world.rotor.getDefaultState());
        for (int x = 1; x <= SIZE; x++) layout.place(x, 1, 0, rotor);
        try (var f = new ControllerFixture(1, 1, 6)) {
            var driver = new ControllerFixture.Driver();
            driver.automatic = true;
            driver.duration = 1;
            var def = new MachineDefinition(
                    f.definition.meta, layout.build(), f.definition.behavior, f.definition.visual);
            var tile = new TileController(def, EnumFacing.NORTH, f.types, driver);
            tile.attach(f.scheduler, f.index, world);
            while (f.index.pendingCount() != 0) f.validator.tick(world);
            world.reads = 0;
            for (int tick = 1; tick <= 24; tick++) {
                f.validator.tick(world);
                f.scheduler.tick(tick);
                f.scheduler.awaitIdle();
            }
            assertTrue(driver.starts > 5);
            assertEquals(SIZE, world.reads);
            assertEquals(SIZE, world.writes);
            for (var state : world.states) assertSame(world.rotor.getStateFromMeta(1), state);

            // A single disable still takes effect immediately. Rapid redstone changes
            // must not restart the update at the same first slice every tick.
            tile.setDisabled(true);
            assertSame(world.rotor.getDefaultState(), world.states[0]);
            tile.setDisabled(false);
            world.finish(f);
            int stableWrites = world.writes;
            for (int i = 0; i < 24; i++) {
                tile.setDisabled((i & 1) == 0);
                f.validator.tick(world);
            }
            world.finish(f);
            assertEquals(stableWrites, world.writes);
            for (var state : world.states) assertSame(world.rotor.getStateFromMeta(1), state);
            for (int period : new int[] {3, 4, 8}) {
                int before = world.writes;
                for (int tick = 0; tick < period * 6; tick++) {
                    tile.setDisabled(tick % period < period / 2);
                    f.validator.tick(world);
                }
                world.finish(f);
                assertEquals("period " + period, before, world.writes);
            }
            tile.setDisabled(true);
            for (int i = 0; i < 9; i++) f.validator.tick(world);
            assertSame(world.rotor.getStateFromMeta(1), world.states[0]);
            world.finish(f);
            for (var state : world.states) assertSame(world.rotor.getDefaultState(), state);
            tile.setDisabled(false);
            world.finish(f);
            for (var state : world.states) assertSame(world.rotor.getStateFromMeta(1), state);
            int runningWrites = world.writes;
            tile.slots().get(0).abort();
            world.finish(f);
            assertEquals(runningWrites + SIZE, world.writes);
            for (var state : world.states) assertSame(world.rotor.getDefaultState(), state);
            tile.detach();
        }
    }

    @Test
    public void breakingFreshlyFormedGiantStructureClearsOnlyTheDyedPrefix() {
        World world = new World();
        var layout = StructureBlueprint.builder();
        var casing = BlockMatcher.of(world.casing);
        for (int x = 1; x <= SIZE; x++) layout.place(x, 0, 0, casing);
        boolean reset = MMCEUConfig.current.server.resetCasingColorOnUnform;
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MMCEUConfig.current.server.resetCasingColorOnUnform = true;
            var def = new MachineDefinition(
                    f.definition.meta, layout.build(), f.definition.behavior, f.definition.visual);
            var tile = new TileController(def, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            // Form directly so only the initial immediate slice (32 cells) is dyed before breaking.
            tile.structure().onStructureFormed(new int[0]);
            assertEquals(StructureState.FORMED, tile.structure().structureState());
            int dyedInitially = world.tiles;
            assertEquals(32, dyedInitially);

            tile.structure().resetCasingColorsIfFormed();
            tile.detach();
            world.finish(f);
            assertEquals(dyedInitially * 2, world.tiles);
            for (TileCasing cell : world.casings) assertEquals(TileCasing.UNDYED, cell.machineColor());
        } finally {
            MMCEUConfig.current.server.resetCasingColorOnUnform = reset;
        }
    }

    @Test
    public void steadyStateDrainDoesNotSampleClockOnFirstCellOfSubsequentTicks() {
        var world = new World();
        var layout = StructureBlueprint.builder();
        var casing = BlockMatcher.of(world.casing);
        for (int x = 1; x <= SIZE; x++) layout.place(x, 0, 0, casing);
        var compiled = CompiledStructure.compile(layout.build(), EnumFacing.NORTH);
        int[] samples = {0};
        var updates = new StructureVisualUpdates(() -> {
            samples[0]++;
            return 0L;
        });
        int[] visited = {0};
        updates.submit(compiled, world, BlockPos.ORIGIN, new int[0], null, false, false, (w, x, y, z) -> visited[0]++);
        assertEquals(32, visited[0]);
        samples[0] = 0;
        assertEquals(SIZE - 32, updates.tick());
        // Warmed-up 16-cell stride: 1 start + floor((700-32)/16) + 1 final = 43 (no extra cell-1 sample).
        assertTrue("samples=" + samples[0], samples[0] <= 44);
    }

    @Test
    public void shortVisualSubmitDoesNotProbeClockAfterFirstCell() {
        var world = new World();
        var layout = StructureBlueprint.builder();
        var casing = BlockMatcher.of(world.casing);
        var rotor = BlockMatcher.of(world.rotor.getDefaultState());
        for (int x = 1; x <= 6; x++) layout.place(x, 0, 0, casing);
        for (int x = 1; x <= 4; x++) layout.place(x, 1, 0, rotor);
        var compiled = CompiledStructure.compile(layout.build(), EnumFacing.NORTH);
        int[] samples = {0};
        var updates = new StructureVisualUpdates(() -> {
            samples[0]++;
            return 0L;
        });
        int[] visited = {0};
        updates.submit(compiled, world, BlockPos.ORIGIN, new int[0], null, false, false, (w, x, y, z) -> visited[0]++);
        assertEquals(6, visited[0]);
        assertEquals(2, samples[0]);

        samples[0] = 0;
        visited[0] = 0;
        updates.submit(compiled, world, BlockPos.ORIGIN, new int[0], null, true, false, (w, x, y, z) -> visited[0]++);
        assertEquals(4, visited[0]);
        assertEquals(2, samples[0]);
    }

    @Test
    public void reformingMidResetDyesReplacedTailCasingAndReBreakingClearsAll() {
        World world = new World();
        var layout = StructureBlueprint.builder();
        var casing = BlockMatcher.of(world.casing);
        for (int x = 1; x <= SIZE; x++) layout.place(x, 0, 0, casing);
        boolean reset = MMCEUConfig.current.server.resetCasingColorOnUnform;
        try (ControllerFixture f = new ControllerFixture(1, 1, 6)) {
            MMCEUConfig.current.server.resetCasingColorOnUnform = true;
            var def = new MachineDefinition(
                    f.definition.meta, layout.build(), f.definition.behavior, f.definition.visual);
            var tile = new TileController(def, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, world);
            tile.structure().onStructureFormed(new int[0]);
            world.finish(f);
            for (TileCasing cell : world.casings) assertEquals(def.visual.displayColor, cell.machineColor());

            // Break structure: immediate reset clears only prefix (0..31), leaving 32..699 dyed.
            tile.structure()
                    .onStructureBroken(new com.shiver.mmceu.api.structure.StructureDiagnostic.Builder().build());
            assertEquals(TileCasing.UNDYED, world.casings[0].machineColor());
            assertEquals(def.visual.displayColor, world.casings[SIZE - 1].machineColor());

            // Player replaces the last casing with a fresh undyed casing while unformed, then re-forms.
            world.casings[SIZE - 1] = new TileCasing();
            tile.structure().onStructureFormed(new int[0]);
            world.finish(f);
            assertEquals(def.visual.displayColor, world.casings[SIZE - 1].machineColor());
            for (TileCasing cell : world.casings) assertEquals(def.visual.displayColor, cell.machineColor());

            // Break -> re-form (only 32 cells dyed in immediate slice) -> break again must still clear the full tail.
            tile.structure()
                    .onStructureBroken(new com.shiver.mmceu.api.structure.StructureDiagnostic.Builder().build());
            tile.structure().onStructureFormed(new int[0]);
            tile.structure()
                    .onStructureBroken(new com.shiver.mmceu.api.structure.StructureDiagnostic.Builder().build());
            world.finish(f);
            for (TileCasing cell : world.casings) assertEquals(TileCasing.UNDYED, cell.machineColor());
            tile.detach();
        } finally {
            MMCEUConfig.current.server.resetCasingColorOnUnform = reset;
        }
    }
}
