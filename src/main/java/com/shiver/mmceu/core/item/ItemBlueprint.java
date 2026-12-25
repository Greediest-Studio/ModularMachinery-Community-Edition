package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.core.registry.NamespaceAliases;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.NonNullList;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class ItemBlueprint extends Item {
    private static final String KEY = "dynamicmachine";

    public ItemBlueprint() {
        setRegistryName("mmceu", "itemblueprint");
        setTranslationKey("mmceu.itemblueprint");
        setHasSubtypes(true);
    }

    public static void setAssociatedMachine(ItemStack stack, ResourceLocation id) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            stack.setTagCompound(tag = new NBTTagCompound());
        }
        tag.setString(KEY, NamespaceAliases.parse(id.toString()).toString());
    }

    @Nullable
    public static ResourceLocation getAssociatedMachineKey(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || tag.getString(KEY).isEmpty()) {
            return null;
        }
        try {
            return NamespaceAliases.parse(tag.getString(KEY));
        } catch (IllegalArgumentException badId) {
            return null;
        }
    }

    @Nullable
    public static MachineDefinition getAssociatedMachine(ItemStack stack) {
        ResourceLocation id = getAssociatedMachineKey(stack);
        RegistrySnapshot current = RegistryHolder.GLOBAL.current();
        return id == null || current == null ? null : current.machines.get(id);
    }

    @Override
    public void getSubItems(CreativeTabs tab, NonNullList<ItemStack> items) {
        if (!isInCreativeTab(tab)) {
            return;
        }
        RegistrySnapshot current = RegistryHolder.GLOBAL.current();
        if (current == null || current.machines.isEmpty()) {
            items.add(new ItemStack(this));
            return;
        }
        for (MachineDefinition machine : current.machines.values()) {
            ItemStack stack = new ItemStack(this);
            setAssociatedMachine(stack, machine.meta.id);
            items.add(stack);
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World worldIn, List<String> tooltip, ITooltipFlag flagIn) {
        MachineDefinition machine = getAssociatedMachine(stack);
        if (machine == null) {
            ResourceLocation key = getAssociatedMachineKey(stack);
            tooltip.add(TextFormatting.GRAY + (key == null ? I18n.format("tooltip.machinery.empty") : key.toString()));
        } else {
            tooltip.add(TextFormatting.GRAY
                    + I18n.format("tooltip.machinery.blueprint", TextFormatting.YELLOW + machine.meta.localizedName()));
        }
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        ResourceLocation id = getAssociatedMachineKey(stack);
        if (world.isRemote && id != null) {
            MMCEUMod.proxy.inspect(id);
        }
        return new ActionResult<>(id == null ? EnumActionResult.PASS : EnumActionResult.SUCCESS, stack);
    }

    @Override
    public EnumActionResult onItemUse(
            EntityPlayer player, World world, BlockPos pos, EnumHand hand, EnumFacing side, float x, float y, float z) {
        if (!world.isBlockLoaded(pos)) {
            return EnumActionResult.PASS;
        }
        if (!(world.getBlockState(pos).getBlock() instanceof BlockController)) {
            return EnumActionResult.PASS;
        }
        ItemStack held = player.getHeldItem(hand);
        ResourceLocation id = getAssociatedMachineKey(held);
        if (id == null
                || RegistryHolder.GLOBAL.current() == null
                || !RegistryHolder.GLOBAL.current().machines.containsKey(id)
                || !world.isBlockModifiable(player, pos)
                || !player.canPlayerEdit(pos, side, held)) {
            return EnumActionResult.PASS;
        }
        TileEntity existing = world.getTileEntity(pos);
        if (existing instanceof TileController controller && controller.structure() != null) {
            return EnumActionResult.PASS;
        }
        if (!world.isRemote) {
            net.minecraft.block.state.IBlockState state = world.getBlockState(pos);
            TileEntity current = world.getTileEntity(pos);
            TileController tile;
            if (current instanceof TileController) {
                tile = (TileController) current;
            } else {
                tile = new TileController();
                world.setTileEntity(pos, tile);
            }
            if (tile.ownerUuid() == null) {
                tile.setOwner(player.getUniqueID(), player.getName());
            }
            ItemStack copy = held.copy();
            copy.setCount(1);
            tile.setBlueprintStack(copy);
            if (!player.capabilities.isCreativeMode) {
                held.shrink(1);
            }
            tile.markDirty();
            world.notifyBlockUpdate(pos, state, state, 3);
        }
        return EnumActionResult.SUCCESS;
    }
}
