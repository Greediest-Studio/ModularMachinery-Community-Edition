package com.shiver.mmceu.structure.compiled;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.StructureDiagnostic;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import com.shiver.mmceu.structure.validation.StructureDiagnosticCodec;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import org.junit.BeforeClass;
import org.junit.Test;

public class StructureMemoryAndScaleTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    private static StructureBlueprint giant() {
        StructureBlueprint.Builder builder = StructureBlueprint.builder();
        BlockMatcher shell = BlockMatcher.wildcard(Blocks.STONE);
        BlockMatcher frame = BlockMatcher.wildcard(Blocks.IRON_BLOCK);
        BlockMatcher port = BlockMatcher.wildcard(Blocks.HOPPER);
        for (int y = 0; y < 160; y++) {
            for (int z = 0; z < 160; z++) {
                for (int x = 0; x < 160; x++) {
                    if ((x | y | z) == 0) {
                        continue;
                    }
                    if (y == 0 && (x & 15) == 8 && (z & 15) == 8) {
                        builder.slot(x, y, z, port, FunctionalSlotKind.HATCH);
                    } else if (x == 0 || y == 0 || z == 0 || x == 159 || y == 159 || z == 159) {
                        builder.place(x, y, z, shell);
                    } else if ((x & 15) == 8 && (z & 15) == 8) {
                        builder.place(x, y, z, frame);
                    }
                }
            }
        }
        return builder.build();
    }

    @Test
    public void giantSpansAllSectionsAndStaysBelowBudget() throws Exception {
        StructureBlueprint blueprint = giant();
        int expected = 160 * 160 * 160 - 158 * 158 * 158 - 1 + 100 * 158;
        assertEquals(expected, blueprint.core.size());
        ExecutorService workers = Executors.newFixedThreadPool(4);
        long[] one = new long[5], four = new long[5];
        CompiledStructure north = null;
        CompiledStructureSet set = null;
        try {
            for (int round = -2; round < one.length; round++) {
                long start = System.nanoTime();
                north = CompiledStructure.compile(blueprint, EnumFacing.NORTH);
                long mid = System.nanoTime();
                set = CompiledStructureSet.compileAsync(blueprint, workers).get(30, TimeUnit.SECONDS);
                long end = System.nanoTime();
                if (round >= 0) {
                    one[round] = mid - start;
                    four[round] = end - mid;
                }
            }
        } finally {
            workers.shutdownNow();
        }
        assertEquals(1000, north.sectionCount());
        assertEquals(1000, north.relativeSectionCount());
        assertEquals(100, north.functionalSlots.size());
        assertEquals(3, north.paletteSize());
        assertEquals(159, north.maxX);
        assertEquals(159, north.maxY);
        assertEquals(159, north.maxZ);
        for (HorizontalRotation rotation : HorizontalRotation.values()) {
            CompiledStructure c = set.get(rotation.facing);
            int count = 0;
            for (int i = 0; i < c.sectionCount(); i++) {
                StructureSection section = c.section(i);
                assertEquals(1, section.indexWidth());
                int visited = 0;
                for (int idx = section.nextIndex(0); idx != -1; idx = section.nextIndex(idx + 1)) {
                    int x = section.offsetX + (idx & 15), y = section.offsetY + (idx >>> 8);
                    int z = section.offsetZ + ((idx >>> 4) & 15);
                    assertSame(section, c.sectionAt(x, y, z));
                    assertEquals(section.paletteIndex(idx), c.paletteIndexAt(x, y, z));
                    visited++;
                }
                assertEquals(section.nonEmptyCount, visited);
                count += visited;
            }
            assertEquals(expected, count);
            for (int i = 0; i < blueprint.core.size(); i++) {
                int x = blueprint.core.x(i), z = blueprint.core.z(i);
                assertEquals(
                        blueprint.core.matcher(blueprint.core.paletteIndex(i)),
                        c.matcherAt(rotation.x(x, z), blueprint.core.y(i), rotation.z(x, z)));
            }
            assertTrue(new Footprint().measure(c) < 16_000_000L);
        }
        Footprint single = new Footprint(), all = new Footprint();
        long singleBytes = single.measure(north), allBytes = all.measure(set);
        assertEquals(1, all.palettes);
        Arrays.sort(one);
        Arrays.sort(four);
        System.out.printf(
                Locale.ROOT,
                "160^3 cells=%d sections=%d slots=%d single=%d B (%.4f MB), objects=%d, median=%.3f ms%n",
                expected,
                north.sectionCount(),
                north.functionalSlots.size(),
                singleBytes,
                singleBytes / 1e6,
                single.seen.size(),
                one[2] / 1e6);
        System.out.printf(
                Locale.ROOT,
                "four orientations=%d B (%.4f MB), objects=%d, shared palettes=%d, parallel median=%.3f ms%n",
                allBytes,
                allBytes / 1e6,
                all.seen.size(),
                all.palettes,
                four[2] / 1e6);
        assertTrue("Single compiled structure retained estimate " + singleBytes, singleBytes < 16_000_000L);
    }

    private static final class Footprint {
        final IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        int palettes;

        long measure(Object object) throws IllegalAccessException {
            if (object == null
                    || object instanceof Enum
                    || object instanceof net.minecraft.block.Block
                    || object == java.util.Collections.emptySet()
                    || seen.put(object, true) != null) {
                return 0;
            }
            Class<?> type = object.getClass();
            if (object instanceof BlockMatcher[]) {
                palettes++;
            }
            if (type.isArray()) {
                int n = Array.getLength(object);
                Class<?> component = type.getComponentType();
                long bytes = align(24L + (long) width(component) * n);
                if (!component.isPrimitive()) {
                    for (Object child : (Object[]) object) {
                        bytes += measure(child);
                    }
                }
                return bytes;
            }
            assertTrue(
                    "Unexpected retained type " + type,
                    type.getName().startsWith("com.shiver.mmceu.")
                            || type.getName().startsWith("it.unimi.dsi.fastutil."));
            long fields = 16, children = 0;
            for (Class<?> c = type; c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers())) {
                        continue;
                    }
                    fields += width(field.getType());
                    if (!field.getType().isPrimitive()) {
                        field.setAccessible(true);
                        children += measure(field.get(object));
                    }
                }
            }
            return align(fields) + children;
        }

        private static int width(Class<?> type) {
            if (type == byte.class || type == boolean.class) {
                return 1;
            }
            if (type == short.class || type == char.class) {
                return 2;
            }
            if (type == int.class || type == float.class) {
                return 4;
            }
            return 8;
        }

        private static long align(long bytes) {
            return (bytes + 7) & ~7L;
        }
    }

    @Test
    public void wordBoundariesAndUnsignedPaletteIdsAreLossless() {
        StructureBlueprint.Builder builder = StructureBlueprint.builder();
        for (int i = 0; i < 4096; i++) {
            NBTTagCompound nbt = new NBTTagCompound();
            nbt.setInteger("id", i);
            builder.place(
                    16 + (i & 15),
                    i >>> 8,
                    (i >>> 4) & 15,
                    BlockMatcher.wildcard(Blocks.STONE).withNbt(nbt));
        }
        CompiledStructure compiled = CompiledStructure.compile(builder.build(), EnumFacing.NORTH);
        StructureSection section = compiled.section(0);
        assertEquals(2, section.indexWidth());
        assertEquals(4096, section.nonEmptyCount);
        for (int i = 0; i < 4096; i++) {
            assertEquals(i, section.nextIndex(i));
            assertEquals(i, section.paletteIndex(i));
        }
        assertEquals(-1, section.nextIndex(4096));
        assertEquals(-1, section.paletteIndex(-1));
    }

    @Test
    public void faultsTruncateAtSixteenAndRoundTripWithTotalIntact() {
        StructureDiagnostic.Builder b = new StructureDiagnostic.Builder();
        StructureDiagnostic.FaultKind[] kinds = StructureDiagnostic.FaultKind.values();
        for (int i = 0; i < 257; i++) {
            b.add(i - 50, i + 100, -i, kinds[i % kinds.length], "外壳 #" + i);
        }
        StructureDiagnostic d = b.build();
        b.add(0, 0, 0, kinds[0], "later");
        assertEquals(257, d.totalFaults);
        assertEquals(16, d.faults.size());
        assertEquals("外壳 #15", d.faults.get(15).expectedSummary);
        assertThrows(UnsupportedOperationException.class, () -> d.faults.clear());
        ByteBuf buf = Unpooled.buffer();
        try {
            StructureDiagnosticCodec.write(buf, d);
            StructureDiagnosticCodec.write(buf, new StructureDiagnostic.Builder().build());
            assertEquals(d, StructureDiagnosticCodec.read(buf));
            assertEquals(0, StructureDiagnosticCodec.read(buf).totalFaults);
            assertFalse(buf.isReadable());
            buf.writeByte(1).writeZero(12).writeByte(255);
            assertThrows(IllegalArgumentException.class, () -> StructureDiagnosticCodec.read(buf));
        } finally {
            buf.release();
        }
    }
}
