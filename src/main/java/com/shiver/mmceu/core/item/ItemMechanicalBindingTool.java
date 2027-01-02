package com.shiver.mmceu.core.item;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.resource.BiomeResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.DimensionResourceType;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

public final class ItemMechanicalBindingTool extends Item {
    public static final String TAG_BINDING = "MMCEBinding";
    public static final String TAG_DIMENSION = "Dimension";
    public static final String TAG_BIOME = "Biome";

    public ItemMechanicalBindingTool() {
        setRegistryName(new ResourceLocation(MMCEUConstants.MODID, "mechanical_binding_tool"));
        setTranslationKey(MMCEUConstants.MODID + ".mechanical_binding_tool");
        setMaxStackSize(1);
    }

    @Override
    public ActionResult<ItemStack> onItemRightClick(World world, EntityPlayer player, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        if (!player.isSneaking()) {
            return new ActionResult<>(EnumActionResult.PASS, stack);
        }
        if (!world.isRemote) {
            captureCurrentLocation(stack, world, player);
            player.sendStatusMessage(new TextComponentTranslation("item.mmceu.mechanical_binding_tool.bound"), true);
        }
        return new ActionResult<>(EnumActionResult.SUCCESS, stack);
    }

    @Override
    public EnumActionResult onItemUse(
            EntityPlayer player,
            World world,
            BlockPos pos,
            EnumHand hand,
            EnumFacing facing,
            float hitX,
            float hitY,
            float hitZ) {
        ItemStack stack = player.getHeldItem(hand);
        if (player.isSneaking()) {
            if (!world.isRemote) {
                captureCurrentLocation(stack, world, player);
                player.sendStatusMessage(
                        new TextComponentTranslation("item.mmceu.mechanical_binding_tool.bound"), true);
            }
            return EnumActionResult.SUCCESS;
        }
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        TileEntity tile = world.getTileEntity(pos);
        if (!(tile instanceof TileHatch hatch)) {
            return EnumActionResult.PASS;
        }
        BiomeResourceType.Detector biomeDetector = findConfigurableBiome(hatch);
        DimensionResourceType.Detector dimDetector = findConfigurableDimension(hatch);
        if (biomeDetector == null && dimDetector == null) {
            return EnumActionResult.PASS;
        }
        NBTTagCompound binding = getBinding(stack);
        if (binding == null) {
            player.sendStatusMessage(new TextComponentTranslation("item.mmceu.mechanical_binding_tool.empty"), true);
            return EnumActionResult.FAIL;
        }
        if (biomeDetector != null && binding.hasKey(TAG_BIOME)) {
            biomeDetector.bindBiome(binding.getString(TAG_BIOME));
            player.sendStatusMessage(new TextComponentTranslation("item.mmceu.mechanical_binding_tool.applied"), true);
            return EnumActionResult.SUCCESS;
        }
        if (dimDetector != null && binding.hasKey(TAG_DIMENSION)) {
            dimDetector.bindDimension(binding.getInteger(TAG_DIMENSION));
            player.sendStatusMessage(new TextComponentTranslation("item.mmceu.mechanical_binding_tool.applied"), true);
            return EnumActionResult.SUCCESS;
        }
        return EnumActionResult.PASS;
    }

    @Nullable
    private static BiomeResourceType.Detector findConfigurableBiome(TileHatch hatch) {
        List<BiomeResourceType.Detector> list = new ArrayList<>(1);
        hatch.collectResourceHandlers(BuiltinResources.BIOME, list);
        for (BiomeResourceType.Detector detector : list) {
            if (detector.isConfigurable()) {
                return detector;
            }
        }
        return null;
    }

    @Nullable
    private static DimensionResourceType.Detector findConfigurableDimension(TileHatch hatch) {
        List<DimensionResourceType.Detector> list = new ArrayList<>(1);
        hatch.collectResourceHandlers(BuiltinResources.DIMENSION, list);
        for (DimensionResourceType.Detector detector : list) {
            if (detector.isConfigurable()) {
                return detector;
            }
        }
        return null;
    }

    public static void captureCurrentLocation(ItemStack stack, World world, EntityPlayer player) {
        int dim = world.provider == null ? 0 : world.provider.getDimension();
        Biome biome = world.getBiome(player.getPosition());
        ResourceLocation reg = biome == null ? null : biome.getRegistryName();
        writeBinding(stack, dim, reg == null ? null : reg.toString());
    }

    public static void writeBinding(ItemStack stack, int dimensionId, @Nullable String biomeRegistryName) {
        NBTTagCompound binding = stack.getOrCreateSubCompound(TAG_BINDING);
        binding.setInteger(TAG_DIMENSION, dimensionId);
        if (biomeRegistryName != null && !biomeRegistryName.trim().isEmpty()) {
            binding.setString(TAG_BIOME, BiomeResourceType.normalize(biomeRegistryName));
        } else {
            binding.removeTag(TAG_BIOME);
        }
    }

    @Nullable
    public static NBTTagCompound getBinding(ItemStack stack) {
        return stack.getSubCompound(TAG_BINDING);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World worldIn, List<String> tooltip, ITooltipFlag flagIn) {
        tooltip.add(I18n.format("item.mmceu.mechanical_binding_tool.tooltip"));
        NBTTagCompound binding = getBinding(stack);
        if (binding == null) {
            tooltip.add(I18n.format("item.mmceu.mechanical_binding_tool.unbound"));
            return;
        }
        if (binding.hasKey(TAG_DIMENSION)) {
            tooltip.add(I18n.format("item.mmceu.mechanical_binding_tool.dimension", binding.getInteger(TAG_DIMENSION)));
        }
        if (binding.hasKey(TAG_BIOME)) {
            tooltip.add(I18n.format("item.mmceu.mechanical_binding_tool.biome", binding.getString(TAG_BIOME)));
        }
    }
}
