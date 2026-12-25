package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.compat.ae2.PktMEStackSize;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;

import java.io.IOException;

/**
 * Restored original MMCE ME Item Output Bus per-slot stack size configuration sub-screen
 * using {@code textures/gui/stacksize.png}.
 */
public final class GuiMEItemOutputBusStackSize extends GuiScreen {
    public static final ResourceLocation TEXTURE_STACK_SIZE = new ResourceLocation("mmceu", "textures/gui/stacksize.png");
    private static final int GUI_WIDTH = 176;
    private static final int GUI_HEIGHT = 107;

    private final GuiMEItemBus parent;
    private final HatchContainer container;
    private int guiLeft;
    private int guiTop;
    private GuiTextField sizeField;
    private int currentValue;

    public GuiMEItemOutputBusStackSize(GuiMEItemBus parent) {
        this.parent = parent;
        this.container = parent.container;
        int synced = container.syncedData().getInteger("MEOutputStackSize");
        this.currentValue = synced > 0 ? synced : Integer.MAX_VALUE;
    }

    @Override
    public void initGui() {
        super.initGui();
        this.guiLeft = (this.width - GUI_WIDTH) / 2;
        this.guiTop = (this.height - GUI_HEIGHT) / 2;
        this.buttonList.clear();

        // Aligned to the baked 76x12 recessed input box at (60, 55) in textures/gui/stacksize.png (176x107).
        sizeField = new GuiTextField(0, fontRenderer, guiLeft + 62, guiTop + 57, 72, 10);
        sizeField.setEnableBackgroundDrawing(false);
        sizeField.setTextColor(0xFFFFFF);
        sizeField.setMaxStringLength(MathExpr.MAX_LENGTH);
        sizeField.setFocused(true);
        sizeField.setText(Integer.toString(currentValue));

        int[] xs = {20, 48, 82, 120};
        int[] widths = {22, 28, 32, 38};
        for (int i = 0, step = 1; i < xs.length; i++, step *= 10) {
            addButton(new GuiButton(1 + i, guiLeft + xs[i], guiTop + 32, widths[i], 20, "+" + step));
            addButton(new GuiButton(5 + i, guiLeft + xs[i], guiTop + 69, widths[i], 20, "-" + step));
        }
        addButton(new GuiButton(11, guiLeft + 127, guiTop + 6, 42, 18, I18n.format("gui.meitembus.stack_size.back")));
        addButton(new GuiButton(10, guiLeft + 138, guiTop + 53, 32, 15, I18n.format("gui.done")));
    }

    private void adjust(long delta) {
        long parsed = parseCurrent();
        long next = Math.max(1L, Math.min((long) Integer.MAX_VALUE, parsed + delta));
        currentValue = (int) next;
        sizeField.setText(Integer.toString(currentValue));
    }

    private int parseCurrent() {
        return MathExpr.evaluate(sizeField.getText(), currentValue);
    }

    private void commitAndReturn() {
        int committed = parseCurrent();
        currentValue = committed;
        MMCEUNetwork.CHANNEL.sendToServer(new PktMEStackSize(container.hatch().getPos(), committed));
        mc.displayGuiScreen(parent);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case 1 -> adjust(1);
            case 2 -> adjust(10);
            case 3 -> adjust(100);
            case 4 -> adjust(1000);
            case 5 -> adjust(-1);
            case 6 -> adjust(-10);
            case 7 -> adjust(-100);
            case 8 -> adjust(-1000);
            case 10 -> commitAndReturn();
            case 11 -> mc.displayGuiScreen(parent);
            default -> {}
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        sizeField.mouseClicked(mouseX, mouseY, mouseButton);
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            mc.displayGuiScreen(parent);
            return;
        }
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            commitAndReturn();
            return;
        }
        sizeField.textboxKeyTyped(typedChar, keyCode);
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        sizeField.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bindTexture(TEXTURE_STACK_SIZE);
        drawTexturedModalRect(guiLeft, guiTop, 0, 0, GUI_WIDTH, GUI_HEIGHT);
        String title = I18n.format("gui.meitembus.stack_size.name");
        fontRenderer.drawString(fontRenderer.trimStringToWidth(title, 116), guiLeft + 8, guiTop + 11, 0x404040);
        sizeField.drawTextBox();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() { return false; }
}
