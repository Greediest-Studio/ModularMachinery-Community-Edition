package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.machine.TileController;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class ItemMachineProjector extends Item {
    public ItemMachineProjector() {
        setRegistryName("mmceu", "machineprojector");
        setTranslationKey("mmceu.machine_projector");
        setMaxStackSize(1);
    }
    @Override public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand,
                                                EnumFacing side, float x, float y, float z) {
        if (!world.isBlockLoaded(pos)) return EnumActionResult.PASS;
        if (!(world.getTileEntity(pos) instanceof TileController tile) || tile.structure() == null || tile.structure().definition == null) return EnumActionResult.PASS;
        if (world.isRemote) MMCEUMod.proxy.project((TileController) world.getTileEntity(pos));
        return EnumActionResult.SUCCESS;
    }
}
