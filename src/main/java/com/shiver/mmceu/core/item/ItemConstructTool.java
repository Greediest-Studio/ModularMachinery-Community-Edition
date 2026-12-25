package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktAssemblyRequest;
import com.shiver.mmceu.core.network.PktCopyToClipboard;
import com.shiver.mmceu.core.network.PktSyncSelection;
import com.shiver.mmceu.machine.TileController;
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
    public boolean onBlockStartBreak(ItemStack itemstack, BlockPos pos, EntityPlayer player) {
        World world = player.world;
        if (!world.isRemote && player instanceof EntityPlayerMP mp) {
            ConstructSelection.Selection sel =
                    ConstructSelection.setPos1(player.getUniqueID(), pos, world.provider.getDimension());
            MMCEUNetwork.CHANNEL.sendTo(new PktSyncSelection(sel), mp);
            player.sendMessage(
                    new TextComponentTranslation("message.constructtool.pos1", pos.getX(), pos.getY(), pos.getZ()));
        }
        return true;
    }

    @Override
    public EnumActionResult onItemUse(
            EntityPlayer player, World world, BlockPos pos, EnumHand hand, EnumFacing side, float x, float y, float z) {
        if (!world.isBlockLoaded(pos)) {
            return EnumActionResult.PASS;
        }
        if (world.getTileEntity(pos) instanceof TileController tile) {
            if (world.isRemote) {
                int size = player.isSneaking() || tile.structure() == null
                        ? -1
                        : MMCEUMod.proxy.projectedSize(tile.machineId(), world.provider.getDimension());
                MMCEUNetwork.CHANNEL.sendToServer(new PktAssemblyRequest(pos, hand, player.isSneaking(), size));
            }
            return EnumActionResult.SUCCESS;
        }
        if (!world.isRemote && player instanceof EntityPlayerMP mp) {
            if (player.isSneaking()) {
                exportSelection(mp, world);
            } else {
                ConstructSelection.Selection sel =
                        ConstructSelection.setPos2(player.getUniqueID(), pos, world.provider.getDimension());
                MMCEUNetwork.CHANNEL.sendTo(new PktSyncSelection(sel), mp);
                player.sendMessage(
                        new TextComponentTranslation("message.constructtool.pos2", pos.getX(), pos.getY(), pos.getZ()));
            }
        }
        return EnumActionResult.SUCCESS;
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        if (!world.isRemote && player instanceof EntityPlayerMP mp) {
            if (player.isSneaking()) {
                exportSelection(mp, world);
            } else {
                ConstructSelection.clearServer(player.getUniqueID());
                MMCEUNetwork.CHANNEL.sendTo(new PktSyncSelection(ConstructSelection.Selection.EMPTY), mp);
                player.sendMessage(new TextComponentTranslation("message.constructtool.cleared"));
            }
        }
        return new ActionResult<>(EnumActionResult.SUCCESS, stack);
    }

    private static void exportSelection(EntityPlayerMP player, World world) {
        ConstructSelection.Selection sel = ConstructSelection.getServer(player.getUniqueID());
        if (!sel.isComplete() || sel.dimension != world.provider.getDimension()) {
            player.sendMessage(new TextComponentTranslation("message.structurebuild.empty"));
            return;
        }
        if (sel.volume() > ConstructSelection.MAX_VOLUME) {
            player.sendMessage(
                    new TextComponentTranslation("message.constructtool.too_large", ConstructSelection.MAX_VOLUME));
            return;
        }
        ConstructSelection.ExportResult result =
                ConstructSelection.exportWorld(world, sel, "exported_machine", "Exported Machine");
        if (result.blockCount == 0) {
            player.sendMessage(new TextComponentTranslation("message.structurebuild.empty"));
            return;
        }
        MMCEUNetwork.CHANNEL.sendTo(new PktCopyToClipboard(result.json), player);
        player.sendMessage(new TextComponentTranslation("message.constructtool.exported", result.blockCount));
    }
}
