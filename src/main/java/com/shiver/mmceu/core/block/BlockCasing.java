package com.shiver.mmceu.core.block;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IStringSerializable;
import net.minecraft.util.NonNullList;
import java.util.Locale;

public final class BlockCasing extends Block {
    public enum Variant implements IStringSerializable {
        PLAIN, VENT, FIREBOX, GEARBOX, REINFORCED, CIRCUITRY;
        @Override public String getName() { return name().toLowerCase(Locale.ROOT); }
    }
    public static final PropertyEnum<Variant> CASING = PropertyEnum.create("casing", Variant.class);
    public BlockCasing() {
        super(Material.IRON);
        setRegistryName("mmceu", "blockcasing");
        setTranslationKey("mmceu.blockcasing");
        setDefaultState(blockState.getBaseState().withProperty(CASING, Variant.PLAIN));
        setHardness(3);
    }
    @Override protected BlockStateContainer createBlockState() { return new BlockStateContainer(this, CASING); }
    @Override public int getMetaFromState(IBlockState state) { return state.getValue(CASING).ordinal(); }
    @Override public int damageDropped(IBlockState state) { return getMetaFromState(state); }
    @Override public IBlockState getStateFromMeta(int meta) {
        Variant[] variants = Variant.values();
        return getDefaultState().withProperty(CASING, meta >= 0 && meta < variants.length ? variants[meta] : Variant.PLAIN);
    }
    @Override public void getSubBlocks(CreativeTabs tab, NonNullList<ItemStack> items) {
        for (Variant variant : Variant.values()) items.add(new ItemStack(this, 1, variant.ordinal()));
    }
}
