package com.shiver.mmceu.structure.compiled;

import static net.minecraft.util.EnumFacing.*;
import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.api.structure.BlockPredicate;
import com.shiver.mmceu.api.structure.FunctionalSlot;
import com.shiver.mmceu.api.structure.FunctionalSlotKind;
import com.shiver.mmceu.api.structure.MatchFailure;
import com.shiver.mmceu.structure.spec.MachineBehaviorSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.MachineMeta;
import com.shiver.mmceu.structure.spec.MachineVisualSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import net.minecraft.block.BlockFurnace;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class CompiledStructureRotationTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void asymmetricCoreRotatesAcrossNegativeSectionsAndSharesPalette() throws Exception {
        BlockMatcher stone = BlockMatcher.of(Blocks.STONE.getDefaultState());
        BlockMatcher furnace =
                BlockMatcher.of(Blocks.FURNACE.getDefaultState().withProperty(BlockFurnace.FACING, NORTH));
        NBTTagCompound metadata = new NBTTagCompound();
        metadata.setString("modifier", "speed");
        StructureBlueprint blueprint = StructureBlueprint.builder()
                .slot(-17, -1, 5, furnace, FunctionalSlotKind.HATCH, "feed", 8, metadata)
                .slot(18, 16, -33, stone, FunctionalSlotKind.MODIFIER)
                .place(2, 4, 3, BlockMatcher.of(Blocks.STONE.getDefaultState()))
                .build();
        metadata.setString("modifier", "changed");
        CompiledStructureSet set = CompiledStructureSet.compile(blueprint);
        ExecutorService workers = Executors.newFixedThreadPool(4);
        CompiledStructureSet parallel;
        try {
            parallel = CompiledStructureSet.compileAsync(blueprint, workers).get(10, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
        }
        BlockPos origin = new BlockPos(-120, 63, 97);
        int[][] expected = {
            {-17, 5, 18, -33, 2, 3}, {5, 17, -33, -18, 3, -2}, {17, -5, -18, 33, -2, -3}, {-5, -17, 33, 18, -3, 2}
        };
        for (HorizontalRotation rotation : HorizontalRotation.values()) {
            CompiledStructure c = set.get(rotation.facing), other = parallel.get(rotation.facing);
            int[] p = expected[rotation.ordinal()];
            assertEquals(3, c.totalBlockCount);
            assertEquals(3, c.sectionCount());
            assertEquals(5, c.paletteSize());
            assertEquals(Math.min(p[0], p[2]), c.minX);
            assertEquals(Math.max(p[0], p[2]), c.maxX);
            assertEquals(-1, c.minY);
            assertEquals(16, c.maxY);
            assertEquals(Math.min(p[1], p[3]), c.minZ);
            assertEquals(Math.max(p[1], p[3]), c.maxZ);
            assertNull(c.matcherAt(0, 0, 0));
            assertNull(c.sectionAt(p[0], 16, p[1]));
            assertNull(c.matcherAt(p[0], -1, p[1] + 1));
            assertEquals(stone, c.matcherAt(p[4], 4, p[5]));
            assertSame(set.get(NORTH).matcherAt(18, 16, -33), c.matcherAt(p[2], 16, p[3]));
            assertNull(c.matcherAt(p[0], -1, p[1])
                    .match(Blocks.FURNACE.getDefaultState().withProperty(BlockFurnace.FACING, rotation.facing), null));
            assertEquals(2, c.functionalSlots.size());
            assertTrue(c.functionalSlots.get(0).rx < c.functionalSlots.get(1).rx);
            FunctionalSlot slot = c.functionalSlots.at(p[0], -1, p[1]);
            assertEquals(FunctionalSlotKind.HATCH, slot.kind);
            assertEquals("feed", slot.selectorTag);
            assertEquals(Integer.valueOf(8), slot.groupId);
            assertEquals(c.paletteIndexAt(p[0], -1, p[1]), slot.matcherPaletteIndex);
            assertNull(c.functionalSlots.at(p[0] + 65536, -1, p[1]));
            slot.metadata().setString("modifier", "changed");
            assertEquals("speed", slot.metadata().getString("modifier"));
            assertEquals(c.paletteSize(), other.paletteSize());
            for (int i = 0; i < c.paletteSize(); i++) {
                assertEquals(c.matcher(i), other.matcher(i));
            }
            for (int i = 0; i < c.sectionCount(); i++) {
                StructureSection a = c.section(i), b = other.section(i);
                assertEquals(a.offsetX, b.offsetX);
                assertEquals(a.offsetZ, b.offsetZ);
                for (int j = 0; j < 4096; j++) {
                    assertEquals(a.paletteIndex(j), b.paletteIndex(j));
                }
            }
            assertEquals(origin.add(p[0], -1, p[1]), rotation.toWorld(origin, -17, -1, 5));
            for (int x = -1023; x <= 1023; x++) {
                for (int z : new int[] {-1023, -512, -256, -159, -16, -1, 0, 16, 159, 256, 512, 1023}) {
                    assertEquals(new BlockPos(x, 9, z), rotation.toLocal(origin, rotation.toWorld(origin, x, 9, z)));
                }
            }
        }
        assertThrows(IllegalArgumentException.class, () -> set.get(UP));
    }

    @Test
    public void statesWildcardNbtAndCallbackHaveDistinctFailuresAndStableKeys() {
        IBlockState plain = Blocks.STONE.getDefaultState(), variant = Blocks.STONE.getStateFromMeta(1);
        BlockMatcher plainOnly = BlockMatcher.of(plain);
        assertFalse(plainOnly.requiresTileNbt());
        assertEquals(MatchFailure.MISSING, plainOnly.match(Blocks.AIR.getDefaultState(), null));
        assertEquals(MatchFailure.WRONG_BLOCK, plainOnly.match(Blocks.DIRT.getDefaultState(), null));
        assertEquals(MatchFailure.WRONG_STATE, plainOnly.match(variant, null));
        assertNull(BlockMatcher.wildcard(Blocks.STONE).match(variant, null));
        BlockMatcher both = BlockMatcher.of(plain, variant);
        assertEquals(both, BlockMatcher.of(variant, plain, plain));
        assertEquals(both.hashCode(), BlockMatcher.of(variant, plain).hashCode());
        assertNull(both.match(variant, null));
        assertTrue(both.describeExpected().contains("stone"));
        NBTTagCompound tag = new NBTTagCompound(), sub = new NBTTagCompound();
        sub.setInteger("tier", 2);
        tag.setTag("data", sub);
        BlockMatcher nbt = both.withNbt(tag), equivalent = both.withNbt(tag.copy());
        assertTrue(nbt.requiresTileNbt());
        assertEquals(MatchFailure.WRONG_NBT, nbt.match(plain, null));
        sub.setString("other", "allowed");
        assertNull(nbt.match(plain, tag));
        sub.setInteger("tier", 3);
        assertEquals(MatchFailure.WRONG_NBT, nbt.match(plain, tag));
        assertEquals(equivalent, nbt);
        assertEquals(equivalent.hashCode(), nbt.hashCode());
        BlockPredicate condition = (state, data) -> state == plain;
        BlockMatcher custom = both.withPredicate("plain", condition);
        assertEquals(MatchFailure.WRONG_STATE, custom.match(variant, null));
        assertEquals(custom, both.withPredicate("plain", condition));
        assertNotEquals(custom, both.withPredicate("plain", (state, data) -> true));
    }

    @Test
    public void machineDefinitionFreezesInputsAndNormalizesLegacyId() throws Exception {
        List<String> values = new ArrayList<>(Collections.singletonList("normal"));
        MachineMeta meta = new MachineMeta(
                new ResourceLocation("modularmachinery:mill"), "machine.mill", "Mill", 0x112233, values, 4, true);
        MachineBehaviorSpec behavior =
                new MachineBehaviorSpec(32, MachineBehaviorSpec.FailurePolicy.STILL, values, true);
        values.clear();
        StructureBlueprint.Builder builder =
                StructureBlueprint.builder().place(1, 0, 0, BlockMatcher.wildcard(Blocks.STONE));
        StructureBlueprint frozen = builder.build();
        builder.place(2, 0, 0, BlockMatcher.wildcard(Blocks.DIRT));
        MachineVisualSpec visual = new MachineVisualSpec(null, true, null, 0xff0000);
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            MachineDefinition definition = MachineDefinition.compileAsync(meta, frozen, behavior, visual, worker)
                    .get(10, TimeUnit.SECONDS);
            assertEquals("mmceu:mill", definition.meta.id.toString());
            assertEquals(4, definition.meta.maxExecutionSlots);
            assertEquals("normal", definition.meta.modes.get(0));
            assertEquals(1, definition.behavior.smartInterfacePresets.size());
            assertThrows(UnsupportedOperationException.class, () -> definition.meta.modes.clear());
            assertEquals(1, definition.compiled.get(WEST).totalBlockCount);
            assertNull(definition.compiled.get(NORTH).matcherAt(2, 0, 0));
        } finally {
            worker.shutdownNow();
        }
    }

    @Test
    public void parallelPalettesInternLocallyPreservingOrderedCandidatesTagsAndPredicates() throws Exception {
        IBlockState north = Blocks.FURNACE.getDefaultState().withProperty(BlockFurnace.FACING, NORTH);
        IBlockState stone = Blocks.STONE.getDefaultState();
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setInteger("grade", 3);
        BlockPredicate check = (state, tag) -> tag != null && tag.getBoolean("enabled");
        ExecutorService workers = Executors.newFixedThreadPool(16);
        try {
            List<java.util.concurrent.Future<BlockMatcher>> results = new ArrayList<>();
            for (int thread = 0; thread < 16; thread++) {
                results.add(workers.submit(() -> {
                    StructureBlueprint.Builder build = StructureBlueprint.builder();
                    for (int i = 1; i <= 1000; i++) {
                        build.place(
                                i % 32,
                                0,
                                i / 32,
                                BlockMatcher.of(north, stone, north)
                                        .withNbt(nbt)
                                        .withPredicate("on", check));
                    }
                    build.place(
                            1, 1, 0, BlockMatcher.of(stone, north).withNbt(nbt).withPredicate("on", check));
                    CompiledStructure c =
                            CompiledStructureSet.compile(build.build()).get(NORTH);
                    BlockMatcher first = c.matcherAt(1, 0, 0);
                    for (int i = 2; i <= 1000; i++) {
                        assertSame(first, c.matcherAt(i % 32, 0, i / 32));
                    }
                    assertEquals(java.util.Arrays.asList(north, stone), first.variants());
                    assertEquals(
                            java.util.Arrays.asList(stone, north),
                            c.matcherAt(1, 1, 0).variants());
                    return first;
                }));
            }
            BlockMatcher original = results.get(0).get(10, TimeUnit.SECONDS);
            for (int i = 1; i < results.size(); i++) {
                BlockMatcher fresh = results.get(i).get(10, TimeUnit.SECONDS);
                assertNotSame(original, fresh);
                assertEquals(original, fresh);
            }
            BlockMatcher rotated = original;
            EnumFacing direction = NORTH;
            for (int i = 0; i < 4; i++) {
                rotated = rotated.rotated(net.minecraft.util.Rotation.COUNTERCLOCKWISE_90);
                direction = direction.rotateYCCW();
                assertSame(direction, rotated.variants().get(0).getValue(BlockFurnace.FACING));
                assertEquals(nbt, rotated.placementNbt());
                assertEquals(MatchFailure.WRONG_STATE, rotated.match(stone, nbt));
            }
            assertTrue(original.samePaletteEntry(rotated));
            BlockMatcher plain = BlockMatcher.of(stone);
            assertSame(plain, plain.rotated(net.minecraft.util.Rotation.CLOCKWISE_90));
        } finally {
            workers.shutdownNow();
        }
    }
}
