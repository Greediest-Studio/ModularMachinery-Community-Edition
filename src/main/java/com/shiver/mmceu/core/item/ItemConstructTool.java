package com.shiver.mmceu.core.item;

import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktSyncSelection;
import com.shiver.mmceu.machine.BlockControllerBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;

public final class ItemConstructTool extends Item {
    public ItemConstructTool() {
        setRegistryName("mmceu", "itemconstructtool");
        setTranslationKey("mmceu.itemconstructtool");
        setMaxStackSize(1);
    }

    @Override
    public boolean onBlockStartBreak(ItemStack stack, BlockPos pos, EntityPlayer player) {
        return true;
    }

    @Override
    public EnumActionResult onItemUse(
            EntityPlayer player, World world, BlockPos pos, EnumHand hand, EnumFacing side, float x, float y, float z) {
        if (hand != EnumHand.MAIN_HAND || !world.isBlockLoaded(pos)) return EnumActionResult.PASS;
        if (world.isRemote || !(player instanceof EntityPlayerMP mp)) return EnumActionResult.SUCCESS;
        int dim = world.provider.getDimension();
        ConstructSelection.Selection previous = ConstructSelection.getServer(player.getUniqueID());
        if (player.isSneaking()) {
            if (world.getBlockState(pos).getBlock() instanceof BlockControllerBase) {
                if (!previous.isComplete() || previous.dimension != dim) {
                    mp.sendMessage(new TextComponentTranslation(
                            previous.isComplete()
                                    ? "message.constructtool.dimension"
                                    : "message.structurebuild.empty"));
                } else {
                    SelectionExport.start(mp, previous, pos);
                }
            }
        } else {
            boolean first = previous.pos1 == null || previous.isComplete() || previous.dimension != dim;
            ConstructSelection.Selection next = first
                    ? ConstructSelection.setPos1(player.getUniqueID(), pos, dim)
                    : ConstructSelection.setPos2(player.getUniqueID(), pos, dim);
            MMCEUNetwork.CHANNEL.sendTo(new PktSyncSelection(next), mp);
            mp.sendMessage(new TextComponentTranslation(
                    first ? "message.constructtool.pos1" : "message.constructtool.pos2",
                    pos.getX(),
                    pos.getY(),
                    pos.getZ()));
        }
        return EnumActionResult.SUCCESS;
    }

    static void clear(EntityPlayerMP player) {
        ConstructSelection.clearServer(player.getUniqueID());
        MMCEUNetwork.CHANNEL.sendTo(new PktSyncSelection(ConstructSelection.Selection.EMPTY), player);
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        if (hand == EnumHand.MAIN_HAND
                && player.isSneaking()
                && !world.isRemote
                && player instanceof EntityPlayerMP mp) {
            clear(mp);
            player.sendMessage(new TextComponentTranslation("message.constructtool.cleared"));
        }
        return new ActionResult<>(EnumActionResult.SUCCESS, player.getHeldItem(hand));
    }
}
