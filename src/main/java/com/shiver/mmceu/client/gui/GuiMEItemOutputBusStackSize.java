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
        sizeField.setMaxStringLength(10);
        sizeField.setFocused(true);
        sizeField.setText(Integer.toString(currentValue));

        // Top row: +1, +10, +100, +1000
        addButton(new GuiButton(1, guiLeft + 12, guiTop + 22, 36, 20, "+1"));
        addButton(new GuiButton(2, guiLeft + 51, guiTop + 22, 36, 20, "+10"));
        addButton(new GuiButton(3, guiLeft + 90, guiTop + 22, 36, 20, "+100"));
        addButton(new GuiButton(4, guiLeft + 129, guiTop + 22, 36, 20, "+1000"));

        // Middle row flanking the recessed box: Back (left) & Done (right)
        addButton(new GuiButton(11, guiLeft + 8, guiTop + 51, 48, 20, I18n.format("gui.meitembus.stack_size.back")));
        addButton(new GuiButton(10, guiLeft + 138, guiTop + 51, 32, 20, I18n.format("gui.done")));

        // Bottom row: -1, -10, -100, -1000
        addButton(new GuiButton(5, guiLeft + 12, guiTop + 78, 36, 20, "-1"));
        addButton(new GuiButton(6, guiLeft + 51, guiTop + 78, 36, 20, "-10"));
        addButton(new GuiButton(7, guiLeft + 90, guiTop + 78, 36, 20, "-100"));
        addButton(new GuiButton(8, guiLeft + 129, guiTop + 78, 36, 20, "-1000"));
    }

    private void adjust(long delta) {
        long parsed = parseCurrent();
        long next = Math.max(1L, Math.min((long) Integer.MAX_VALUE, parsed + delta));
        currentValue = (int) next;
        sizeField.setText(Integer.toString(currentValue));
    }

    private long parseCurrent() {
        try {
            long parsed = Long.parseLong(sizeField.getText().trim());
            return Math.max(1L, Math.min((long) Integer.MAX_VALUE, parsed));
        } catch (NumberFormatException ignored) {
            return currentValue;
        }
    }

    private void commitAndReturn() {
        int committed = (int) parseCurrent();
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
        if (Character.isDigit(typedChar)
                || keyCode == Keyboard.KEY_BACK || keyCode == Keyboard.KEY_DELETE
                || keyCode == Keyboard.KEY_LEFT || keyCode == Keyboard.KEY_RIGHT
                || keyCode == Keyboard.KEY_HOME || keyCode == Keyboard.KEY_END) {
            sizeField.textboxKeyTyped(typedChar, keyCode);
        }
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
        fontRenderer.drawString(I18n.format("gui.meitembus.stack_size.name"), guiLeft + 8, guiTop + 7, 0x404040);
        sizeField.drawTextBox();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() { return false; }
}
