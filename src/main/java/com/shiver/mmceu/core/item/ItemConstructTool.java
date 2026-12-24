package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.machine.TileController;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktAssemblyRequest;

public final class ItemConstructTool extends Item {
    public ItemConstructTool() {
        setRegistryName("mmceu", "itemconstructtool");
        setTranslationKey("mmceu.itemconstructtool");
        setMaxStackSize(1);
    }
    @Override public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand,
                                                EnumFacing side, float x, float y, float z) {
        if (!world.isBlockLoaded(pos)) return EnumActionResult.PASS;
        if (!(world.getTileEntity(pos) instanceof TileController)) return EnumActionResult.PASS;
        if (world.isRemote) MMCEUNetwork.CHANNEL.sendToServer(new PktAssemblyRequest(pos, hand, player.isSneaking()));
        return EnumActionResult.SUCCESS;
    }
}
