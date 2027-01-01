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
    private static final int TANK_LEFT = 15;
    private static final int TANK_TOP = 10;
    private static final int TANK_WIDTH = 20;
    private static final int TANK_HEIGHT = 61;
    private static final int ENERGY_BAR_LEFT = 44;
    private static final int ENERGY_BAR_TOP = 59;
    private static final int ENERGY_BAR_WIDTH = 121;
    private static final int ENERGY_BAR_HEIGHT = 10;
    private static final int TEXT_COLOR = 0x404040;
    private static final int BAR_BORDER_COLOR = 0xFF3A3A3A;
    private static final int BAR_BACKGROUND_COLOR = 0xFF171717;
    private static final int BAR_FILL_COLOR = 0xFFE04B37;

    public GuiLiquidEnergizer(HatchContainer container) {
        super(container);
        xSize = 176;
        ySize = 166;
        container.positionOriginal(null, 0, 8, 84);
    }

    private boolean isOverTank(int x, int y) {
        int left = guiLeft + TANK_LEFT;
        int top = guiTop + TANK_TOP;
        return x >= left && x < left + TANK_WIDTH && y >= top && y < top + TANK_HEIGHT;
    }

    private boolean isOverEnergyBar(int x, int y) {
        int left = guiLeft + ENERGY_BAR_LEFT;
        int top = guiTop + ENERGY_BAR_TOP;
        return x >= left && x < left + ENERGY_BAR_WIDTH && y >= top && y < top + ENERGY_BAR_HEIGHT;
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        if (button == 0 && isOverTank(x, y)) {
            MMCEUNetwork.CHANNEL.sendToServer(HatchAction.interactTank(container.windowId));
        } else {
            super.mouseClicked(x, y, button);
        }
    }

    @Override
    protected void renderHoveredToolTip(int x, int y) {
        var data = container.syncedData();
        List<String> lines = new ArrayList<>();
        if (isOverTank(x, y)) {
            FluidStack stack = FluidStack.loadFluidStackFromNBT(data.getCompoundTag("Fuel"));
            lines.add(stack == null ? I18n.format(KEY + "empty") : stack.getLocalizedName());
            lines.add(I18n.format(KEY + "amount.fluid", data.getLong("Amount0"), data.getLong("Capacity0")));
            long ratio = data.getLong("Ratio");
            if (ratio > 0) {
                lines.add(I18n.format(KEY + "conversion", ratio));
            }
        } else if (isOverEnergyBar(x, y)) {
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
        fontRenderer.drawString(I18n.format(KEY + "title"), 44, 8, TEXT_COLOR);
        fontRenderer.drawString(I18n.format(KEY + "fluid"), 44, 27, TEXT_COLOR);
        fontRenderer.drawString(I18n.format(KEY + "energy"), 44, 45, TEXT_COLOR);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 94, TEXT_COLOR);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int x, int y) {
        var data = container.syncedData();
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(GuiContainerFluidHatch.TEXTURES_FLUID_HATCH);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, ySize);

        FluidStack stack = FluidStack.loadFluidStackFromNBT(data.getCompoundTag("Fuel"));
        if (stack != null && stack.getFluid().getStill(stack) != null) {
            int height = (int)
                    Math.ceil((double) TANK_HEIGHT * data.getLong("Amount0") / Math.max(1, data.getLong("Capacity0")));
            int tint = stack.getFluid().getColor(stack);
            GlStateManager.color((tint >> 16 & 255) / 255f, (tint >> 8 & 255) / 255f, (tint & 255) / 255f, 1);
            mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
            var sprite = mc.getTextureMapBlocks()
                    .getAtlasSprite(stack.getFluid().getStill(stack).toString());
            drawTexturedModalRect(
                    guiLeft + TANK_LEFT, guiTop + TANK_TOP + TANK_HEIGHT - height, sprite, TANK_WIDTH, height);
            GlStateManager.color(1, 1, 1, 1);
            mc.getTextureManager().bindTexture(GuiContainerFluidHatch.TEXTURES_FLUID_HATCH);
            drawTexturedModalRect(guiLeft + TANK_LEFT, guiTop + TANK_TOP, 176, 0, TANK_WIDTH, TANK_HEIGHT);
        }

        int left = guiLeft + ENERGY_BAR_LEFT;
        int top = guiTop + ENERGY_BAR_TOP;
        drawRect(left, top, left + ENERGY_BAR_WIDTH, top + ENERGY_BAR_HEIGHT, BAR_BORDER_COLOR);
        drawRect(left + 1, top + 1, left + ENERGY_BAR_WIDTH - 1, top + ENERGY_BAR_HEIGHT - 1, BAR_BACKGROUND_COLOR);
        int innerWidth = ENERGY_BAR_WIDTH - 2;
        int fillWidth =
                (int) Math.ceil((double) innerWidth * data.getLong("Amount") / Math.max(1, data.getLong("Capacity")));
        if (fillWidth > 0) {
            drawRect(left + 1, top + 1, left + 1 + fillWidth, top + ENERGY_BAR_HEIGHT - 1, BAR_FILL_COLOR);
        }
    }
}
