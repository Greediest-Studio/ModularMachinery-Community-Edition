package com.shiver.mmceu.assembly;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.assembly.StructureMaterialAggregator.Ingredient;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import java.util.Map;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.item.Item;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.fluids.FluidRegistry;
import org.junit.BeforeClass;
import org.junit.Test;

public class StructureMaterialAggregatorTest {
    @BeforeClass
    public static void init() {
        Bootstrap.register();
    }

    @Test
    public void mergeDistinctMatchersAndMultiplyOnlySelectedSlices() {
        BlockMatcher stone = BlockMatcher.wildcard(Blocks.STONE);
        DynamicPatternSpec slice = DynamicPatternSpec.builder("arm")
                .start(3, 0, 0)
                .step(0, 1, 0)
                .repeats(0, 12)
                .place(0, 0, 0, BlockMatcher.of(Blocks.STONE.getDefaultState()))
                .place(1, 0, 0, BlockMatcher.wildcard(Blocks.WATER))
                .place(2, 0, 0, BlockMatcher.wildcard(Blocks.LAVA))
                .build();
        CompiledStructure structure = CompiledStructure.compile(
                StructureBlueprint.builder()
                        .place(-19, -2, 3, stone)
                        .place(1, 0, 0, stone)
                        .place(2, 0, 0, BlockMatcher.of(Blocks.FLOWING_WATER.getDefaultState()))
                        .dynamic(slice)
                        .build(),
                EnumFacing.WEST);
        assertEquals(2, StructureMaterialAggregator.aggregate(structure, 0).size());
        Map<Ingredient, Long> materials = StructureMaterialAggregator.aggregate(structure, 5);
        assertEquals(3, materials.size());
        materials.forEach((key, units) -> {
            if (!key.isFluid()) {
                assertSame(Item.getItemFromBlock(Blocks.STONE), key.item().getItem());
                assertEquals(7L, units.longValue());
            } else if (key.fluid().getFluid() == FluidRegistry.WATER) {
                assertEquals(6000L, units.longValue());
            } else {
                assertSame(FluidRegistry.LAVA, key.fluid().getFluid());
                assertEquals(5000L, units.longValue());
            }
        });
        assertThrows(IllegalArgumentException.class, () -> StructureMaterialAggregator.aggregate(structure));
        assertThrows(IllegalArgumentException.class, () -> StructureMaterialAggregator.aggregate(structure, 13));
    }

    @Test
    public void metadataAndTileTagsStayDistinctAndKeysAreDefensive() {
        BlockMatcher wool = BlockMatcher.of(Blocks.WOOL.getStateFromMeta(1));
        NBTTagCompound nbt = new NBTTagCompound();
        nbt.setString("label", "first");
        BlockMatcher chest = BlockMatcher.wildcard(Blocks.CHEST);
        BlockMatcher first = chest.withNbt(nbt);
        nbt.setString("label", "second");
        CompiledStructure structure = CompiledStructure.compile(
                StructureBlueprint.builder()
                        .place(1, 1, 1, wool)
                        .place(2, 1, 1, BlockMatcher.of(Blocks.WOOL.getStateFromMeta(2)))
                        .place(3, 1, 1, first)
                        .place(4, 1, 1, chest.withNbt(nbt))
                        .build(),
                EnumFacing.NORTH);
        Map<Ingredient, Long> result = StructureMaterialAggregator.aggregate(structure);
        assertEquals(4, result.size());
        for (Ingredient key : result.keySet()) {
            key.item().setCount(0);
            assertEquals(Long.valueOf(1), result.get(key));
            assertEquals(1, key.item().getCount());
        }
        first.placementNbt().setString("label", "mutated");
        assertEquals("first", first.placementNbt().getString("label"));
    }

    @Test
    public void placementAndMaterialCountsFollowDeclarationOrderInTheSamePalette() {
        BlockMatcher stoneFirst = BlockMatcher.of(Blocks.STONE.getDefaultState(), Blocks.DIRT.getDefaultState());
        BlockMatcher dirtFirst = BlockMatcher.of(Blocks.DIRT.getDefaultState(), Blocks.STONE.getDefaultState());
        assertSame(Blocks.STONE.getDefaultState(), stoneFirst.representativeState());
        assertSame(Blocks.DIRT.getDefaultState(), dirtFirst.representativeState());
        CompiledStructure structure = CompiledStructure.compile(
                StructureBlueprint.builder()
                        .place(1, 0, 0, stoneFirst)
                        .place(2, 0, 0, dirtFirst)
                        .place(3, 0, 0, stoneFirst)
                        .build(),
                EnumFacing.NORTH);
        AssemblyPlan plan = new AssemblyPlan(structure);
        assertSame(Blocks.STONE.getDefaultState(), plan.target(0).state);
        assertSame(Blocks.DIRT.getDefaultState(), plan.target(1).state);
        Map<Ingredient, Long> materials = StructureMaterialAggregator.aggregate(structure);
        assertEquals(2, materials.size());
        assertEquals(Long.valueOf(2), materials.get(plan.target(0).material));
        assertEquals(Long.valueOf(1), materials.get(plan.target(1).material));
    }
}
