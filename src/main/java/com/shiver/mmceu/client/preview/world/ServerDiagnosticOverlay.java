package com.shiver.mmceu.client.preview.world;

import com.shiver.mmceu.api.structure.StructureDiagnostic;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;

final class ServerDiagnosticOverlay {
    private final BlockPos controller;
    private final ResourceLocation machine;
    private final EnumFacing facing;
    private final StructureDiagnostic diagnostic;
    private final long expiry = Minecraft.getSystemTime() + 10_000L;
    private final int dimension = Minecraft.getMinecraft().world.provider.getDimension();

    ServerDiagnosticOverlay(
            BlockPos controller, ResourceLocation machine, EnumFacing facing, StructureDiagnostic diagnostic) {
        this.controller = controller;
        this.machine = machine;
        this.facing = facing;
        this.diagnostic = diagnostic;
    }

    boolean matches(BlockPos controller, ResourceLocation machine, EnumFacing facing) {
        return this.controller.equals(controller) && this.machine.equals(machine) && this.facing == facing;
    }

    boolean render(float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.world.provider.getDimension() != dimension || Minecraft.getSystemTime() >= expiry) {
            return false;
        }
        Entity camera = mc.getRenderViewEntity();
        if (camera == null) {
            return true;
        }
        double cx = camera.lastTickPosX + (camera.posX - camera.lastTickPosX) * partialTicks;
        double cy = camera.lastTickPosY + (camera.posY - camera.lastTickPosY) * partialTicks;
        double cz = camera.lastTickPosZ + (camera.posZ - camera.lastTickPosZ) * partialTicks;
        GlStateManager.disableTexture2D();
        GlStateManager.disableDepth();
        GlStateManager.depthMask(false);
        GlStateManager.glLineWidth(2.0F);
        try {
            for (StructureDiagnostic.Fault fault : diagnostic.faults) {
                double x = fault.x - cx, y = fault.y - cy, z = fault.z - cz;
                float green = 0.1F, blue = 0.1F;
                switch (fault.kind) {
                    case WRONG_STATE:
                    case WRONG_BLOCK:
                        green = 0.55F;
                        break;
                    case WRONG_NBT:
                        blue = 1.0F;
                        break;
                    case CHUNK_UNLOADED:
                        green = 0.95F;
                        break;
                    default:
                        break;
                }
                RenderGlobal.drawBoundingBox(x, y, z, x + 1, y + 1, z + 1, 1, green, blue, 1);
            }
        } finally {
            GlStateManager.glLineWidth(1.0F);
            GlStateManager.depthMask(true);
            GlStateManager.enableDepth();
            GlStateManager.enableTexture2D();
            GlStateManager.color(1, 1, 1, 1);
        }
        return true;
    }
}
