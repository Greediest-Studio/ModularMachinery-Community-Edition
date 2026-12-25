package com.shiver.mmceu.assembly;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.structure.compiled.CompiledDynamicPattern;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.compiled.StructureSection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.init.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.IFluidBlock;

public final class StructureMaterialAggregator {
    private StructureMaterialAggregator() {}

    public static Map<Ingredient, Long> aggregate(CompiledStructure structure, int... repeats) {
        targetSize(structure, repeats);
        int[] counts = new int[structure.paletteSize()];
        for (int s = 0; s < structure.sectionCount(); s++) {
            StructureSection section = structure.section(s);
            for (int i = section.nextIndex(0); i >= 0; i = section.nextIndex(i + 1)) {
                counts[section.paletteIndex(i)]++;
            }
        }
        for (int p = 0; p < repeats.length; p++) {
            CompiledDynamicPattern.RepeatableSlice slice = structure.dynamicPattern(p).slice;
            for (int i = 0; i < slice.size(); i++) {
                counts[slice.paletteIndex(i)] += repeats[p];
            }
            CompiledDynamicPattern.RepeatableSlice end = structure.dynamicPattern(p).end;
            if (end != null) {
                for (int i = 0; i < end.size(); i++) {
                    counts[end.paletteIndex(i)]++;
                }
            }
        }

        Map<Ingredient, Long> result = new LinkedHashMap<>();
        for (int id = 0; id < counts.length; id++) {
            if (counts[id] == 0) {
                continue;
            }
            BlockMatcher matcher = structure.matcher(id);
            IBlockState state = matcher.representativeState();
            if (state.getMaterial() == Material.AIR) {
                continue;
            }
            Ingredient key = resolve(state, matcher.placementNbt());
            if (key == null) {
                throw new IllegalArgumentException("No material for " + matcher.describeExpected());
            }
            result.merge(key, (long) counts[id] * key.units(), Long::sum);
        }
        return Collections.unmodifiableMap(result);
    }

    static int targetSize(CompiledStructure structure, int[] repeats) {
        if (repeats.length != structure.dynamicPatternCount()) {
            throw new IllegalArgumentException("Wrong repeat count");
        }
        int size = structure.totalBlockCount;
        for (int i = 0; i < repeats.length; i++) {
            CompiledDynamicPattern pattern = structure.dynamicPattern(i);
            pattern.checkRepeats(repeats[i]);
            size += pattern.slice.size() * repeats[i] + (pattern.end == null ? 0 : pattern.end.size());
        }
        return size;
    }

    @Nullable
    public static Ingredient resolve(IBlockState state, @Nullable NBTTagCompound tile) {
        Block block = state.getBlock();
        Fluid fluid = null;
        if (block == Blocks.WATER || block == Blocks.FLOWING_WATER) {
            fluid = FluidRegistry.WATER;
        } else if (block == Blocks.LAVA || block == Blocks.FLOWING_LAVA) {
            fluid = FluidRegistry.LAVA;
        } else if (block instanceof IFluidBlock) {
            fluid = ((IFluidBlock) block).getFluid();
        }
        if (fluid != null) {
            if (block instanceof BlockLiquid && state.getValue(BlockLiquid.LEVEL) != 0) {
                return null;
            }
            return new Ingredient(ItemStack.EMPTY, new FluidStack(fluid, Fluid.BUCKET_VOLUME));
        }
        ItemStack item = new ItemStack(block, 1, block.damageDropped(state));
        if (item.isEmpty()) {
            return null;
        }
        if (tile != null) {
            item.setTagInfo("BlockEntityTag", tile.copy());
        }
        return new Ingredient(item, null);
    }

    public static final class Ingredient {
        private final ItemStack item;
        private final FluidStack fluid;

        private Ingredient(ItemStack item, @Nullable FluidStack fluid) {
            this.item = item;
            this.fluid = fluid;
        }

        public boolean isFluid() {
            return fluid != null;
        }

        public ItemStack item() {
            return item.copy();
        }

        @Nullable
        public FluidStack fluid() {
            return fluid == null ? null : fluid.copy();
        }

        int units() {
            return fluid == null ? 1 : fluid.amount;
        }

        ItemStack itemTemplate() {
            return item;
        }

        FluidStack fluidTemplate() {
            return fluid;
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof Ingredient)) {
                return false;
            }
            Ingredient other = (Ingredient) obj;
            if (fluid != null) {
                return fluid.isFluidEqual(other.fluid);
            }
            return other.fluid == null
                    && ItemStack.areItemsEqual(item, other.item)
                    && ItemStack.areItemStackTagsEqual(item, other.item);
        }

        @Override
        public int hashCode() {
            return fluid != null
                    ? fluid.hashCode()
                    : Objects.hash(item.getItem(), item.getItemDamage(), item.getTagCompound());
        }
    }
}
