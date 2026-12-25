package com.shiver.mmceu.client.renderer;

import com.shiver.mmceu.core.item.ConstructSelection;
import com.shiver.mmceu.core.item.ItemConstructTool;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.opengl.GL11;

/** Renders the active {@link ItemConstructTool} two-point wireframe selection box in-world. */
@SideOnly(Side.CLIENT)
public final class ConstructSelectionRenderer {
    private ConstructSelectionRenderer() {}

    public static void render(float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if (player == null || mc.world == null) return;
        boolean holdingTool = player.getHeldItemMainhand().getItem() instanceof ItemConstructTool
                || player.getHeldItemOffhand().getItem() instanceof ItemConstructTool;
        if (!holdingTool) return;

        ConstructSelection.Selection sel = ConstructSelection.clientSelection();
        if (sel.isEmpty() || sel.dimension != mc.world.provider.getDimension()) return;

        double camX = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks;
        double camY = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks;
        double camZ = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks;

        GlStateManager.pushMatrix();
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(
                GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ZERO);
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GL11.glLineWidth(2.0F);
        GlStateManager.translate(-camX, -camY, -camZ);

        if (sel.pos1 != null) {
            drawBox(sel.pos1, sel.pos1, 0.2F, 0.85F, 1.0F, 0.9F);
        }
        if (sel.pos2 != null) {
            drawBox(sel.pos2, sel.pos2, 1.0F, 0.82F, 0.2F, 0.9F);
        }
        if (sel.isComplete()) {
            drawBox(sel.pos1, sel.pos2, 0.25F, 1.0F, 0.55F, 0.85F);
        }

        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
        GlStateManager.enableTexture2D();
        GlStateManager.disableBlend();
        GlStateManager.popMatrix();
    }

    private static void drawBox(BlockPos a, BlockPos b, float r, float g, float bl, float alpha) {
        int minX = Math.min(a.getX(), b.getX());
        int minY = Math.min(a.getY(), b.getY());
        int minZ = Math.min(a.getZ(), b.getZ());
        int maxX = Math.max(a.getX(), b.getX()) + 1;
        int maxY = Math.max(a.getY(), b.getY()) + 1;
        int maxZ = Math.max(a.getZ(), b.getZ()) + 1;
        AxisAlignedBB box = new AxisAlignedBB(minX, minY, minZ, maxX, maxY, maxZ).grow(0.004D);
        RenderGlobal.drawSelectionBoundingBox(box, r, g, bl, alpha);
    }
}
