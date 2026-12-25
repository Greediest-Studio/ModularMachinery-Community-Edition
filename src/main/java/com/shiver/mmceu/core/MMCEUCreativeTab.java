package com.shiver.mmceu.core;

import com.shiver.mmceu.core.block.ModContent;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.ItemStack;

public final class MMCEUCreativeTab extends CreativeTabs {
    public MMCEUCreativeTab() {
        super("mmceu");
    }

    @Override
    public ItemStack createIcon() {
        return new ItemStack(ModContent.CASING);
    }
}
