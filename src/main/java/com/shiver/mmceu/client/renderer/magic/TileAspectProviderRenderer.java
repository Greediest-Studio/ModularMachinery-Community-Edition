package com.shiver.mmceu.client.renderer.magic;

import com.shiver.mmceu.compat.magic.thaumcraft.TileAspectHatch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.opengl.GL11;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;

@SideOnly(Side.CLIENT)
public final class TileAspectProviderRenderer extends TileEntitySpecialRenderer<TileAspectHatch> {
    @Override
    public void render(
            TileAspectHatch tile, double x, double y, double z, float partialTicks, int destroyStage, float alpha) {
        if (tile == null) {
            return;
        }
        AspectList list = tile.aspectList();
        if (list == null || list.size() == 0) {
            return;
        }
        Aspect[] aspects = list.getAspectsSortedByAmount();
        if (aspects == null || aspects.length == 0 || aspects[0] == null) {
            return;
        }
        Aspect primary = aspects[0];
        if (list.getAmount(primary) <= 0 || primary.getImage() == null) {
            return;
        }

        int color = primary.getColor();
        float r = ((color >> 16) & 0xFF) / 255.0F;
        float g = ((color >> 8) & 0xFF) / 255.0F;
        float b = (color & 0xFF) / 255.0F;
        double bob = Math.sin((Minecraft.getSystemTime() % 3600L) * (Math.PI / 1800.0)) * 0.04;

        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 0.5, y + 1.18 + bob, z + 0.5);
        GlStateManager.rotate(-rendererDispatcher.entityYaw, 0.0F, 1.0F, 0.0F);
        GlStateManager.rotate(rendererDispatcher.entityPitch, 1.0F, 0.0F, 0.0F);
        GlStateManager.scale(0.35F, 0.35F, 0.35F);

        GlStateManager.disableLighting();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        GlStateManager.color(r, g, b, 0.92F);
        bindTexture(primary.getImage());

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        buf.pos(-0.5, -0.5, 0.0).tex(0.0, 1.0).endVertex();
        buf.pos(0.5, -0.5, 0.0).tex(1.0, 1.0).endVertex();
        buf.pos(0.5, 0.5, 0.0).tex(1.0, 0.0).endVertex();
        buf.pos(-0.5, 0.5, 0.0).tex(0.0, 0.0).endVertex();
        tess.draw();

        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        GlStateManager.disableBlend();
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }
}
