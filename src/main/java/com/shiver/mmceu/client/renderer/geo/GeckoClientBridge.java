package com.shiver.mmceu.client.renderer.geo;

import com.shiver.mmceu.client.renderer.StructureVisibility;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

@SideOnly(Side.CLIENT)
public final class GeckoClientBridge {
    private GeckoClientBridge() {}

    public static void init() {
        if (Loader.isModLoaded("crafttweaker")) {
            com.shiver.mmceu.compat.crafttweaker.GeckoModelEventBridge.install();
        }
        ClientRegistry.bindTileEntitySpecialRenderer(
                TileController.class, new TileEntitySpecialRenderer<TileController>() {
                    @Override
                    public boolean isGlobalRenderer(TileController tile) {
                        return StructureVisibility.visible(tile);
                    }

                    @Override
                    public void render(
                            TileController tile, double x, double y, double z, float ticks, int stage, float alpha) {
                        if (StructureVisibility.visible(tile)) {
                            GeoModelRegistry.Model resolved = GeoModelRegistry.model(tile);
                            if (resolved != null) {
                                GeckoControllerPipeline.INSTANCE.collect(tile, resolved);
                            }
                        }
                    }
                });
    }

    public static void reload() {
        GeoModelRegistry.reload();
    }

    public static void clear() {
        GeckoControllerPipeline.INSTANCE.clear();
    }

    public static void draw(ICamera camera) {
        GeckoControllerPipeline.INSTANCE.draw(camera);
    }

    public static boolean hasModel(TileController tile) {
        return GeoModelRegistry.model(tile) != null;
    }

    public static boolean hasModel(MachineDefinition machine) {
        return GeoModelRegistry.model(machine) != null;
    }

    public static void renderPreviewDummy(TileController ctrl, MachineDefinition machine, BlockPos ctrlPos) {
        GeoModelRegistry.Model model = GeoModelRegistry.model(machine);
        if (model == null) {
            return;
        }
        RenderHelper.enableStandardItemLighting();
        GlStateManager.pushMatrix();
        GlStateManager.translate(ctrlPos.getX(), ctrlPos.getY(), ctrlPos.getZ());
        GeckoControllerPipeline.INSTANCE.renderDummy(ctrl, model);
        GlStateManager.popMatrix();
        RenderHelper.disableStandardItemLighting();
    }
}
