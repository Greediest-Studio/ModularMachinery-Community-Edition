package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.machine.TileController;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.machine.BlockController;
import net.minecraft.nbt.NBTTagCompound;
import javax.annotation.Nullable;

public final class ItemBlueprint extends Item {
    private static final String KEY = "dynamicmachine";
    public ItemBlueprint() { setRegistryName("mmceu", "itemblueprint"); setTranslationKey("mmceu.itemblueprint"); }

    public static void setAssociatedMachine(ItemStack stack, ResourceLocation id) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) stack.setTagCompound(tag = new NBTTagCompound());
        tag.setString(KEY, NamespaceAliases.parse(id.toString()).toString());
    }
    @Nullable public static ResourceLocation getAssociatedMachineKey(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || tag.getString(KEY).isEmpty()) return null;
        try { return NamespaceAliases.parse(tag.getString(KEY)); }
        catch (IllegalArgumentException badId) { return null; }
    }

    @Override public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        ResourceLocation id = getAssociatedMachineKey(stack);
        if (world.isRemote && id != null) MMCEUMod.proxy.inspect(id);
        return new ActionResult<>(id == null ? EnumActionResult.PASS : EnumActionResult.SUCCESS, stack);
    }

    @Override public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand,
                                                EnumFacing side, float x, float y, float z) {
        if (!world.isBlockLoaded(pos)) return EnumActionResult.PASS;
        if (!(world.getBlockState(pos).getBlock() instanceof BlockController) || world.getTileEntity(pos) != null)
            return EnumActionResult.PASS;
        ResourceLocation id = getAssociatedMachineKey(player.getHeldItem(hand));
        if (id == null || RegistryHolder.GLOBAL.current() == null || !RegistryHolder.GLOBAL.current().machines.containsKey(id)
                || !world.isBlockModifiable(player, pos) || !player.canPlayerEdit(pos, side, player.getHeldItem(hand)))
            return EnumActionResult.FAIL;
        if (!world.isRemote) {
            net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
            TileController tile = BlockController.create(id, state.getValue(BlockController.FACING));
            if (!world.setBlockState(pos, state.withProperty(BlockController.FORMED, true), 2)) return EnumActionResult.FAIL;
            world.setTileEntity(pos, tile);
            tile.markDirty();
            world.notifyBlockUpdate(pos, state, world.getBlockState(pos), 3);
        }
        return EnumActionResult.SUCCESS;
    }
}
