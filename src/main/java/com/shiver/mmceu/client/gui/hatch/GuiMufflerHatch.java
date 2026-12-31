package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.inventory.Slot;
import net.minecraft.util.ResourceLocation;

/** 消声仓副产物缓存界面：复用原版箱子纹理并按仓室行数动态拼接背景。 */
public final class GuiMufflerHatch extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation CHEST_TEXTURE =
            new ResourceLocation("minecraft", "textures/gui/container/generic_54.png");
    private static final int GUI_WIDTH = 176;
    private static final int BASE_GUI_HEIGHT = 166;
    private static final int SLOT_SIZE = 18;
    private static final int INVENTORY_HEIGHT = 96;
    private static final int INVENTORY_TEXTURE_Y = 126;
    private static final int HEADER_HEIGHT = 17;
    private static final int STRIP_TOP = 4;
    private static final int STRIP_HEIGHT = HEADER_HEIGHT - STRIP_TOP;
    private static final int SLOT_TEXTURE_X = 7;
    private static final int TITLE_COLOR = 0x404040;

    public GuiMufflerHatch(HatchContainer container) {
        super(container);
        xSize = GUI_WIDTH;
        ySize = BASE_GUI_HEIGHT + SLOT_SIZE * (container.schema().rows() - 1);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        String title = I18n.format("tile.mmceu." + container.hatch().spec().id().getPath() + ".name");
        int titleX = (xSize - fontRenderer.getStringWidth(title)) / 2;
        fontRenderer.drawString(title, titleX, 6, TITLE_COLOR);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0f, 1.0f, 1.0f, 1.0f);
        mc.getTextureManager().bindTexture(CHEST_TEXTURE);

        int inventoryTop = ySize - INVENTORY_HEIGHT;
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, xSize, HEADER_HEIGHT);

        // 平铺箱子顶栏空白区域，保留左右边框而不绘制多余空槽位
        for (int y = HEADER_HEIGHT; y < inventoryTop; y += STRIP_HEIGHT) {
            int height = Math.min(STRIP_HEIGHT, inventoryTop - y);
            drawTexturedModalRect(guiLeft, guiTop + y, 0, STRIP_TOP, xSize, height);
        }
        drawTexturedModalRect(guiLeft, guiTop + inventoryTop, 0, INVENTORY_TEXTURE_Y, xSize, INVENTORY_HEIGHT);

        // 绘制实际存在的副产物槽位网格
        Slot first = container.getSlot(0);
        Slot last = container.getSlot(container.hatchItemSlots() - 1);
        drawTexturedModalRect(
                guiLeft + first.xPos - 1,
                guiTop + first.yPos - 1,
                SLOT_TEXTURE_X,
                HEADER_HEIGHT,
                last.xPos - first.xPos + SLOT_SIZE,
                last.yPos - first.yPos + SLOT_SIZE);
    }
}
