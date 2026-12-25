package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.gui.hatch.GuiContainerBase;
import com.shiver.mmceu.compat.ae2.network.PktPatternAction;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

abstract class GuiMETankBus extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation TEX_INPUT = new ResourceLocation("mmceu", "textures/gui/mefluidinputbus.png");
    private static final ResourceLocation TEX_OUTPUT =
            new ResourceLocation("mmceu", "textures/gui/mefluidoutputbus.png");
    static final int TANKS = 9;

    final boolean output;
    final int tankY;
    GuiButton flushBtn;

    GuiMETankBus(HatchContainer container) {
        super(container);
        this.output = container.hatch().spec().role() == HatchRole.OUTPUT;
        this.xSize = 176;
        this.ySize = output ? 204 : 231;
        this.tankY = output ? 26 : 53;
        container.positionOriginal(null, 0, 8, output ? 112 : 149);
    }

    public boolean isOutput() {
        return output;
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (output) {
            flushBtn = addButton(new GuiButton(0, guiLeft - 18, guiTop + 8, 16, 16, "E"));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (output && button.id == 0) {
            MMCEUNetwork.CHANNEL.sendToServer(
                    new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
        }
    }

    public int configSlotAt(int mouseX, int mouseY) {
        if (output) {
            return -1;
        }
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (output || wheel == 0) {
            return;
        }
        int mx = Mouse.getEventX() * width / mc.displayWidth;
        int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        int index = configSlotAt(mx, my);
        if (index < 0 || container.filterTarget(index) <= 0) {
            return;
        }
        int steps = Integer.signum(wheel) * (isShiftKeyDown() ? 10 : 1);
        MMCEUNetwork.CHANNEL.sendToServer(
                new HatchAction(container.windowId, HatchAction.Kind.TANK_SCROLL, index, steps, ItemStack.EMPTY));
    }

    void drawIcon(TextureAtlasSprite sprite, int color, int x, int y, int height) {
        GlStateManager.color(((color >> 16) & 255) / 255F, ((color >> 8) & 255) / 255F, (color & 255) / 255F, 1F);
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        drawTexturedModalRect(x, y, sprite == null ? mc.getTextureMapBlocks().getMissingSprite() : sprite, 16, height);
        GlStateManager.color(1F, 1F, 1F, 1F);
    }

    static String compactAmount(int amount) {
        if (amount < 10000) {
            return Integer.toString(amount);
        }
        int scale = amount >= 1000000000 ? 1000000000 : amount >= 1000000 ? 1000000 : 1000;
        String unit = scale == 1000000000 ? "G" : scale == 1000000 ? "M" : "k";
        int whole = amount / scale;
        int tenth = (amount % scale) / (scale / 10);
        return whole + (whole < 100 && tenth != 0 ? "." + tenth : "") + unit;
    }

    void drawTarget(int index, int x) {
        String label = compactAmount(container.filterTarget(index));
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 16, 45, 200);
        GlStateManager.scale(0.5F, 0.5F, 1F);
        fontRenderer.drawStringWithShadow(label, -fontRenderer.getStringWidth(label), 0, 0xFFFFFFFF);
        GlStateManager.popMatrix();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(output ? TEX_OUTPUT : TEX_INPUT);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
