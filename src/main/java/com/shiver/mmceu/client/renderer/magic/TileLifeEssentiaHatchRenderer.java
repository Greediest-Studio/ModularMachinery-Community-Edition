package com.shiver.mmceu.client.renderer.magic;

import com.shiver.mmceu.compat.magic.bloodmagic.TileLifeEssenceHatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class TileLifeEssentiaHatchRenderer extends TileEntitySpecialRenderer<TileLifeEssenceHatch> {
    @Override
    public void render(
            TileLifeEssenceHatch tile,
            double x,
            double y,
            double z,
            float partialTicks,
            int destroyStage,
            float alpha) {
        if (tile == null) {
            return;
        }
        ItemStack orb = tile.orbStack();
        if (orb.isEmpty()) {
            return;
        }

        long time = Minecraft.getSystemTime();
        float angle = (time % 7200L) * 0.05F;
        double bob = Math.sin((time % 3600L) * (Math.PI / 1800.0)) * 0.04;

        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 0.5, y + 1.15 + bob, z + 0.5);
        GlStateManager.rotate(angle, 0.0F, 1.0F, 0.0F);
        GlStateManager.scale(0.65F, 0.65F, 0.65F);
        RenderHelper.enableStandardItemLighting();
        Minecraft.getMinecraft().getRenderItem().renderItem(orb, ItemCameraTransforms.TransformType.GROUND);
        RenderHelper.disableStandardItemLighting();
        GlStateManager.popMatrix();
    }
}
