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
                int before = tiles + reads;
                fixture.validator.tick(this);
                assertTrue(tiles + reads - before <= 256);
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
            assertTrue(world.tiles + world.writes <= 256);
            assertTrue(f.index.visuals().pendingCount() > 0);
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
}
