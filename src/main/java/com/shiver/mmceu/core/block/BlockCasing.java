package com.shiver.mmceu.core.block;

import java.util.Locale;
import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.init.Items;
import net.minecraft.item.EnumDyeColor;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.BlockRenderLayer;
import net.minecraft.util.IStringSerializable;
import net.minecraft.util.NonNullList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Explosion;
import net.minecraft.world.World;
import net.minecraftforge.oredict.OreDictionary;

public final class BlockCasing extends Block implements com.shiver.mmceu.api.structure.BlockMatcher.Colorable {
    @Override
    public boolean acceptsMachineColor() {
        return true;
    }

    private static final String[] DYE_ORE_NAMES = {
        "dyeBlack", "dyeRed", "dyeGreen", "dyeBrown",
        "dyeBlue", "dyePurple", "dyeCyan", "dyeLightGray",
        "dyeGray", "dyePink", "dyeLime", "dyeYellow",
        "dyeLightBlue", "dyeMagenta", "dyeOrange", "dyeWhite"
    };

    // Ordinals are saved as block and item metadata. Append new variants at the end.
    public enum Variant implements IStringSerializable {
        PLAIN,
        VENT,
        FIREBOX,
        GEARBOX,
        REINFORCED,
        CIRCUITRY,
        HYDRAULIC_CYLINDER,
        SERVO,
        COMPUTER,
        QUANTUM_MATRIX,
        SINGULARITY_ENGINE,
        SPACETIME_CORE;

        @Override
        public String getName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final PropertyEnum<Variant> CASING = PropertyEnum.create("casing", Variant.class);

    public BlockCasing() {
        super(Material.IRON);
        setRegistryName("mmceu", "blockcasing");
        setTranslationKey("mmceu.blockcasing");
        setDefaultState(blockState.getBaseState().withProperty(CASING, Variant.PLAIN));
        setHardness(3);
        setSoundType(SoundType.METAL);
        setResistance(10.0F * 5 / 3);
        setHarvestLevel("pickaxe", 1);
    }

    private boolean isMechanical(IBlockState state) {
        return state.getBlock() == this && state.getValue(CASING).ordinal() >= Variant.HYDRAULIC_CYLINDER.ordinal();
    }

    @Override
    public float getBlockHardness(IBlockState state, World world, BlockPos pos) {
        return isMechanical(state) ? 2.0F : super.getBlockHardness(state, world, pos);
    }

    @Override
    public float getExplosionResistance(World world, BlockPos pos, Entity exploder, Explosion explosion) {
        // The original mechanical casings use setResistance(10), scaled by 3/5 in Block.
        if (world != null && isMechanical(world.getBlockState(pos))) {
            return 6.0F;
        }
        return super.getExplosionResistance(world, pos, exploder, explosion);
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Override
    public TileEntity createTileEntity(World world, IBlockState state) {
        return new TileCasing();
    }

    public static int dyeColorOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return -1;
        }
        if (stack.getItem() == Items.DYE) {
            return EnumDyeColor.byDyeDamage(stack.getMetadata()).getColorValue() & 0xFFFFFF;
        }
        int[] oreIds = OreDictionary.getOreIDs(stack);
        for (int id : oreIds) {
            String name = OreDictionary.getOreName(id);
            for (int dyeMeta = 0; dyeMeta < DYE_ORE_NAMES.length; dyeMeta++) {
                if (DYE_ORE_NAMES[dyeMeta].equals(name)) {
                    return EnumDyeColor.byDyeDamage(dyeMeta).getColorValue() & 0xFFFFFF;
                }
            }
        }
        return -1;
    }

    @Override
    public boolean canRenderInLayer(IBlockState state, BlockRenderLayer layer) {
        return layer == BlockRenderLayer.CUTOUT;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, CASING);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(CASING).ordinal();
    }

    @Override
    public int damageDropped(IBlockState state) {
        return getMetaFromState(state);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        Variant[] variants = Variant.values();
        return getDefaultState()
                .withProperty(CASING, meta >= 0 && meta < variants.length ? variants[meta] : Variant.PLAIN);
    }

    @Override
    public void getSubBlocks(CreativeTabs tab, NonNullList<ItemStack> items) {
        for (Variant variant : Variant.values()) {
            items.add(new ItemStack(this, 1, variant.ordinal()));
        }
    }
}
