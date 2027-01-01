package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.fluids.FluidStack;

public final class GuiLiquidEnergizer extends GuiContainerBase<HatchContainer> {
    private static final String KEY = "gui.mmceu.liquid_energizer_hatch.";

    public GuiLiquidEnergizer(HatchContainer container) {
        super(container);
        xSize = 176;
        ySize = 166;
        container.positionOriginal(null, 0, 8, 84);
    }

    private boolean tank(int x, int y) {
        return x >= guiLeft + 15 && x < guiLeft + 35 && y >= guiTop + 10 && y < guiTop + 71;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        if (button == 0 && tank(x, y)) MMCEUNetwork.CHANNEL.sendToServer(HatchAction.interactTank(container.windowId));
        else super.mouseClicked(x, y, button);
    }

    @Override
    protected void renderHoveredToolTip(int x, int y) {
        var data = container.syncedData();
        List<String> lines = new ArrayList<>();
        if (tank(x, y)) {
            FluidStack stack = FluidStack.loadFluidStackFromNBT(data.getCompoundTag("Fuel"));
            lines.add(stack == null ? I18n.format(KEY + "empty") : stack.getLocalizedName());
            lines.add(I18n.format(KEY + "amount.fluid", data.getLong("Amount0"), data.getLong("Capacity0")));
            if (data.getLong("Ratio") > 0) lines.add(I18n.format(KEY + "conversion", data.getLong("Ratio")));
        } else if (x >= guiLeft + 44 && x < guiLeft + 165 && y >= guiTop + 59 && y < guiTop + 69) {
            lines.add(I18n.format(KEY + "energy"));
            lines.add(I18n.format(KEY + "amount.energy", data.getLong("Amount"), data.getLong("Capacity")));
        } else {
            super.renderHoveredToolTip(x, y);
            return;
        }
        drawHoveringText(lines, x, y);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int x, int y) {
        fontRenderer.drawString(I18n.format(KEY + "title"), 44, 8, 0x404040);
        fontRenderer.drawString(I18n.format(KEY + "fluid"), 44, 27, 0x404040);
        fontRenderer.drawString(I18n.format(KEY + "energy"), 44, 45, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 94, 0x404040);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        var data = container.syncedData();
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(GuiContainerFluidHatch.TEXTURES_FLUID_HATCH);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);
        FluidStack stack = FluidStack.loadFluidStackFromNBT(data.getCompoundTag("Fuel"));
        if (stack != null && stack.getFluid().getStill(stack) != null) {
            int height = (int) Math.ceil(61.0 * data.getLong("Amount0") / Math.max(1, data.getLong("Capacity0")));
            int tint = stack.getFluid().getColor(stack);
            GlStateManager.color((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, 1);
            mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            var sprite = mc.getTextureMapBlocks()
                    .getAtlasSprite(stack.getFluid().getStill(stack).toString());
            drawTexturedModalRect(guiLeft + 15, guiTop + 71 - height, sprite, 20, height);
            GlStateManager.color(1, 1, 1, 1);
            mc.getTextureManager().bindTexture(GuiContainerFluidHatch.TEXTURES_FLUID_HATCH);
            drawTexturedModalRect(guiLeft + 15, guiTop + 10, 176, 0, 20, 61);
        }
        int left = guiLeft + 44, top = guiTop + 59;
        drawRect(left, top, left + 121, top + 10, -12961222);
        drawRect(left + 1, top + 1, left + 120, top + 9, -15263977);
        int width = (int) Math.ceil(119.0 * data.getLong("Amount") / Math.max(1, data.getLong("Capacity")));
        if (width > 0) drawRect(left + 1, top + 1, left + 1 + width, top + 9, -2077897);
    }
}
