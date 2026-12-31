package com.shiver.mmceu.structure.compiled;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

public class CompiledDynamicPatternTest {
    private static BlockMatcher stone;

    @BeforeClass
    public static void init() {
        Bootstrap.register();
        stone = BlockMatcher.wildcard(Blocks.STONE);
    }

    @Test
    public void allOrientationsKeepSliceLocalSlotsAndExactRepeatOffsets() {
        DynamicPatternSpec spec = DynamicPatternSpec.builder("arms")
                .start(8, -1, 14)
                .step(-3, 2, 5)
                .repeats(1, 6)
                .place(0, 0, 0, stone)
                .slot(-1, 2, 3, BlockMatcher.wildcard(Blocks.DIRT), FunctionalSlotKind.HATCH, "port", 2, null)
                .build();
        StructureBlueprint blueprint =
                StructureBlueprint.builder().place(1, 0, 0, stone).dynamic(spec).build();
        CompiledStructureSet set = CompiledStructureSet.compile(blueprint);
        int[][] expected = {
            {8, 14, -3, 5, -1, 3}, {14, -8, 5, 3, 3, 1}, {-8, -14, 3, -5, 1, -3}, {-14, 8, -5, -3, -3, -1}
        };
        for (HorizontalRotation r : HorizontalRotation.values()) {
            int[] e = expected[r.ordinal()];
            CompiledStructure c = set.get(r.facing);
            assertEquals(1, c.totalBlockCount);
            assertEquals(13, c.maxBlockCount);
            assertEquals(2, c.paletteSize());
            assertEquals(1, c.dynamicPatternCount());
            CompiledDynamicPattern p = c.dynamicPattern(0);
            assertEquals(2, p.slice.size());
            assertEquals(1, p.slice.functionalSlots.size());
            assertEquals(e[2], p.dx);
            assertEquals(2, p.dy);
            assertEquals(e[3], p.dz);
            assertThrows(IllegalArgumentException.class, () -> p.checkRepeats(0));
            assertThrows(IllegalArgumentException.class, () -> p.checkRepeats(7));
            assertThrows(IndexOutOfBoundsException.class, () -> p.offsetX(6));
            for (int i = 0; i < 6; i++) {
                int x = e[0] + i * e[2], y = -1 + 2 * i, z = e[1] + i * e[3];
                assertEquals(x, p.offsetX(i));
                assertEquals(y, p.offsetY(i));
                assertEquals(z, p.offsetZ(i));
                assertEquals(stone, c.matcher(p.paletteIndexAt(x, y, z, i + 1)));
                assertNull(c.matcherAt(x, y, z));
                if (i > 0) {
                    assertEquals(-1, p.paletteIndexAt(x, y, z, i));
                }
                FunctionalSlot slot = p.slotAt(x + e[4], y + 2, z + e[5], 6);
                assertSame(p.slice.functionalSlots.get(0), slot);
                assertEquals(e[4], slot.rx);
                assertEquals(2, slot.ry);
                assertEquals(e[5], slot.rz);
                assertEquals("port", slot.selectorTag);
                assertEquals(slot.matcherPaletteIndex, p.paletteIndexAt(x + e[4], y + 2, z + e[5], 6));
                assertTrue(x >= c.minX && x <= c.maxX && z >= c.minZ && z <= c.maxZ);
                boolean covered = false;
                for (int j = 0; j < c.relativeSectionCount(); j++) {
                    if (c.sectionX(j) == (x >> 4) && c.sectionY(j) == (y >> 4) && c.sectionZ(j) == (z >> 4)) {
                        covered = true;
                    }
                }
                assertTrue(covered);
            }
        }
    }

    @Test
    public void controllerOverlapsDuplicateCellsAndInvalidExtentsFailAtFreeze() {
        assertThrows(
                IllegalArgumentException.class,
                () -> StructureBlueprint.builder().place(0, 0, 0, stone).build());
        assertThrows(
                IllegalArgumentException.class,
                () -> StructureBlueprint.builder()
                        .place(1, 0, 0, stone)
                        .place(1, 0, 0, stone)
                        .build());
        assertEquals(
                2,
                StructureBlueprint.builder()
                        .place(-80, 0, 0, stone)
                        .place(80, 0, 0, stone)
                        .build()
                        .core
                        .size());
        assertThrows(
                IllegalArgumentException.class,
                () -> StructureBlueprint.builder()
                        .place(0, -128, 0, stone)
                        .place(0, 128, 0, stone)
                        .build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DynamicPatternSpec.builder("bad")
                        .step(0, 0, 0)
                        .repeats(1, 2)
                        .place(0, 0, 0, stone)
                        .build());
        assertThrows(
                IllegalArgumentException.class,
                () -> DynamicPatternSpec.builder("bad")
                        .step(1, 0, 0)
                        .repeats(3, 2)
                        .place(0, 0, 0, stone)
                        .build());
        DynamicPatternSpec spec = DynamicPatternSpec.builder("optional")
                .start(1, 0, 0)
                .step(1, 0, 0)
                .repeats(0, 159)
                .place(0, 0, 0, stone)
                .build();
        assertThrows(
                IllegalArgumentException.class,
                () -> StructureBlueprint.builder()
                        .place(159, 0, 0, stone)
                        .dynamic(spec)
                        .build());
        assertThrows(
                IllegalArgumentException.class,
                () -> StructureBlueprint.builder()
                        .dynamic(DynamicPatternSpec.builder("bad")
                                .start(1, 0, 0)
                                .step(1, 0, 0)
                                .repeats(0, 1024)
                                .place(0, 0, 0, stone)
                                .build())
                        .build());
        CompiledStructure c = CompiledStructure.compile(
                StructureBlueprint.builder().dynamic(spec).build(), EnumFacing.NORTH);
        assertEquals(-1, c.dynamicPattern(0).paletteIndexAt(1, 0, 0, 0));
        assertEquals(0, c.sectionCount());
        assertEquals(10, c.relativeSectionCount());
        assertEquals(159, c.maxX);
    }

    @Test
    public void readOnlyAccessSkipsUnloadedChunksAndUnnecessaryTiles() {
        NBTTagCompound required = new NBTTagCompound();
        required.setInteger("tier", 2);
        DynamicPatternSpec spec = DynamicPatternSpec.builder("extension")
                .start(2, 0, 0)
                .step(16, 0, 0)
                .repeats(1, 2)
                .place(0, 0, 0, stone)
                .place(1, 0, 0, stone.withNbt(required))
                .build();
        CompiledStructure c = CompiledStructure.compile(
                StructureBlueprint.builder().place(1, 0, 0, stone).dynamic(spec).build(), EnumFacing.NORTH);
        int[] reads = new int[2];
        StructureAccess world = new StructureAccess() {
            @Override
            public boolean isChunkLoaded(int cx, int cz) {
                return cx == -1 && cz == -2;
            }

            @Override
            public IBlockState getBlockState(int x, int y, int z) {
                assertTrue(isChunkLoaded(x >> 4, z >> 4));
                reads[0]++;
                return Blocks.STONE.getDefaultState();
            }

            @Override
            public NBTTagCompound getTileNbt(int x, int y, int z) {
                assertEquals(-13, x);
                reads[1]++;
                return null;
            }

            @Override
            public Object getTileEntity(int x, int y, int z) {
                throw new AssertionError("Unexpected tile");
            }
        };
        StructureDiagnostic.Builder faults = new StructureDiagnostic.Builder();
        c.checkFixedCell(world, -16, 68, -17, 0, 0, 0, faults);
        c.checkFixedCell(world, -16, 68, -17, 1, 0, 0, faults);
        for (int i = 0; i < 2; i++) {
            c.dynamicPattern(0).validateSlice(world, -16, 68, -17, i, faults);
        }
        assertArrayEquals(new int[] {3, 1}, reads);
        StructureDiagnostic result = faults.build();
        assertEquals(3, result.totalFaults);
        assertEquals(StructureDiagnostic.FaultKind.WRONG_NBT, result.faults.get(0).kind);
        assertEquals(StructureDiagnostic.FaultKind.CHUNK_UNLOADED, result.faults.get(1).kind);
        assertEquals(2, result.faults.get(1).x);
    }
}
