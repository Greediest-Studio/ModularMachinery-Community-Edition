package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import org.lwjgl.input.Keyboard;

public final class GuiContainerParallelController extends GuiContainerBase<HatchContainer> {
    private GuiTextField textField;
    private int lastSynced = -1;

    public GuiContainerParallelController(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        container.positionOriginal(null, 0, 8, 84);
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        textField = new GuiTextField(0, fontRenderer, guiLeft + 73, guiTop + 48, 95, 10);
        textField.setMaxStringLength(10);
        lastSynced = currentParallel();
        textField.setText(Integer.toString(lastSynced));

        addButton(new GuiButton(4, guiLeft + 7, guiTop + 26, 30, 20, "-1"));
        addButton(new GuiButton(5, guiLeft + 72, guiTop + 26, 30, 20, "-10"));
        addButton(new GuiButton(6, guiLeft + 139, guiTop + 26, 30, 20, "-100"));

        addButton(new GuiButton(1, guiLeft + 7, guiTop + 60, 30, 20, "+1"));
        addButton(new GuiButton(2, guiLeft + 72, guiTop + 60, 30, 20, "+10"));
        addButton(new GuiButton(3, guiLeft + 139, guiTop + 60, 30, 20, "+100"));
    }

    private int currentParallel() {
        NBTTagCompound data = container.syncedData();
        return Math.max(1, data.hasKey("Parallel") ? data.getInteger("Parallel") : (int) data.getLong("Amount"));
    }

    private int maxParallel() {
        NBTTagCompound data = container.syncedData();
        return Math.max(
                1, data.hasKey("MaxParallel") ? data.getInteger("MaxParallel") : (int) data.getLong("Capacity"));
    }

    private void sendExact(int value) {
        int clamped = Math.max(1, Math.min(maxParallel(), value));
        MMCEUNetwork.CHANNEL.sendToServer(
                new HatchAction(container.windowId, HatchAction.Kind.CONTROL, 1, clamped, ItemStack.EMPTY));
        textField.setText(Integer.toString(clamped));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        int cur = currentParallel();
        switch (button.id) {
            case 1 -> sendExact(cur + 1);
            case 2 -> sendExact(cur + 10);
            case 3 -> sendExact(cur + 100);
            case 4 -> sendExact(cur - 1);
            case 5 -> sendExact(cur - 10);
            case 6 -> sendExact(cur - 100);
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        boolean focusedBefore = textField.isFocused();
        if (textField.mouseClicked(mouseX, mouseY, mouseButton)) {
            return;
        }
        if (focusedBefore) {
            commitField();
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (textField.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitField();
                textField.setFocused(false);
                return;
            }
            if (keyCode == Keyboard.KEY_ESCAPE) {
                textField.setFocused(false);
                return;
            }
            if (Character.isDigit(typedChar)
                    || keyCode == Keyboard.KEY_BACK
                    || keyCode == Keyboard.KEY_DELETE
                    || keyCode == Keyboard.KEY_LEFT
                    || keyCode == Keyboard.KEY_RIGHT
                    || keyCode == Keyboard.KEY_HOME
                    || keyCode == Keyboard.KEY_END) {
                textField.textboxKeyTyped(typedChar, keyCode);
            }
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    private void commitField() {
        try {
            sendExact(Integer.parseInt(textField.getText().trim()));
        } catch (NumberFormatException ignored) {
            textField.setText(Integer.toString(currentParallel()));
        }
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        textField.updateCursorCounter();
        int cur = currentParallel();
        if (cur != lastSynced) {
            lastSynced = cur;
            if (!textField.isFocused()) {
                textField.setText(Integer.toString(cur));
            }
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawStringWithShadow(I18n.format("gui.parallelcontroller.title"), 4, 4, 0xFFFFFF);
        fontRenderer.drawStringWithShadow(
                I18n.format("gui.parallelcontroller.max_value", maxParallel()), 6, 16, 0xFFFFFF);
        fontRenderer.drawStringWithShadow(
                I18n.format("gui.parallelcontroller.current_value", currentParallel()), 6, 49, 0xFFFFFF);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_EMPTY_GUI);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
        textField.drawTextBox();
    }
}
