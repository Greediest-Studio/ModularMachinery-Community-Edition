package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.machine.TileController;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class ItemMachineProjector extends Item {
    public ItemMachineProjector() {
        setRegistryName("mmceu", "machineprojector");
        setTranslationKey("mmceu.machine_projector");
        setMaxStackSize(1);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World worldIn, List<String> tooltip, ITooltipFlag flagIn) {
        tooltip.add(TextFormatting.GRAY + I18n.format("tooltip.modularmachinery.machine_projector"));
    }

    @Override
    public EnumActionResult onItemUse(
            EntityPlayer player, World world, BlockPos pos, EnumHand hand, EnumFacing side, float x, float y, float z) {
        if (!world.isBlockLoaded(pos)) {
            return EnumActionResult.PASS;
        }
        if (!(world.getTileEntity(pos) instanceof TileController tile)
                || tile.structure() == null
                || tile.structure().definition == null) {
            return EnumActionResult.PASS;
        }
        if (world.isRemote) {
            MMCEUMod.proxy.project(tile);
        }
        return EnumActionResult.SUCCESS;
    }
}
