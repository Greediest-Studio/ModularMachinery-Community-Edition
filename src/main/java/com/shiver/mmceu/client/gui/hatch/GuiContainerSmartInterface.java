package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.text.DecimalFormat;
import java.util.IllegalFormatException;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import org.lwjgl.input.Keyboard;

public final class GuiContainerSmartInterface extends GuiContainerBase<HatchContainer> {
    private static final DecimalFormat FLOAT_FMT = new DecimalFormat("0.####");
    private GuiTextField typeField;
    private GuiTextField textField;
    private double lastSyncedNumber = Double.NaN;
    private String lastSyncedString = null;
    private String lastSyncedType = null;

    public GuiContainerSmartInterface(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        container.positionOriginal(null, 0, 8, 84);
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        typeField = new GuiTextField(1, fontRenderer, guiLeft + 98, guiTop + 16, 70, 12);
        typeField.setMaxStringLength(64);
        String rawType = rawTypeKey();
        lastSyncedType = rawType;
        typeField.setText(rawType);

        textField = new GuiTextField(0, fontRenderer, guiLeft + 98, guiTop + 35, 70, 12);
        textField.setMaxStringLength(isStringMode() ? 64 : 16);
        if (isStringMode()) {
            String cur = currentStringValue();
            lastSyncedString = cur;
            textField.setText(cur);
        } else {
            double cur = currentValue();
            lastSyncedNumber = cur;
            textField.setText(formatValue(cur));
        }
        addButton(new GuiButton(0, guiLeft + 120, guiTop + 56, 48, 20, I18n.format("gui.done")));
    }

    private boolean isStringMode() {
        return container.syncedData().getBoolean("SmartStringMode");
    }

    private double currentValue() {
        return container.syncedData().getDouble("SmartValue");
    }

    private String currentStringValue() {
        return container.syncedData().getString("SmartStringValue");
    }

    private static String formatValue(double value) {
        return FLOAT_FMT.format(value);
    }

    private String rawTypeKey() {
        return container.syncedData().getString("SmartType");
    }

    private String displayTypeKey() {
        String key = rawTypeKey();
        return key.isEmpty() ? I18n.format("gui.smartinterface.not_bound") : key;
    }

    private String displayValue() {
        return isStringMode() ? currentStringValue() : formatValue(currentValue());
    }

    private void commitTypeField() {
        String nextType = typeField.getText().trim();
        if (!nextType.equals(rawTypeKey())) {
            MMCEUNetwork.CHANNEL.sendToServer(HatchAction.setText(container.windowId, 0, nextType));
        }
    }

    private void commitValueField() {
        if (isStringMode()) {
            MMCEUNetwork.CHANNEL.sendToServer(HatchAction.setText(container.windowId, 1, textField.getText()));
            return;
        }
        try {
            float val = Float.parseFloat(textField.getText().trim());
            if (!Float.isFinite(val)) {
                return;
            }
            MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(
                    container.windowId, HatchAction.Kind.CONTROL, 2, Float.floatToRawIntBits(val), ItemStack.EMPTY));
        } catch (NumberFormatException ignored) {
            textField.setText(formatValue(currentValue()));
        }
    }

    private void commitAll() {
        commitTypeField();
        commitValueField();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 0) {
            commitAll();
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        boolean typeFocusedBefore = typeField.isFocused();
        boolean valueFocusedBefore = textField.isFocused();
        boolean clickedType = typeField.mouseClicked(mouseX, mouseY, mouseButton);
        boolean clickedValue = textField.mouseClicked(mouseX, mouseY, mouseButton);
        if (clickedType || clickedValue) {
            if (typeFocusedBefore && !clickedType) {
                commitTypeField();
            }
            if (valueFocusedBefore && !clickedValue) {
                commitValueField();
            }
            return;
        }
        if (typeFocusedBefore) {
            commitTypeField();
        }
        if (valueFocusedBefore) {
            commitValueField();
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (typeField.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitTypeField();
                typeField.setFocused(false);
                return;
            }
            if (keyCode == Keyboard.KEY_ESCAPE) {
                typeField.setFocused(false);
                return;
            }
            typeField.textboxKeyTyped(typedChar, keyCode);
            return;
        }
        if (textField.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
                commitValueField();
                textField.setFocused(false);
                return;
            }
            if (keyCode == Keyboard.KEY_ESCAPE) {
                textField.setFocused(false);
                return;
            }
            if (isStringMode()
                    || Character.isDigit(typedChar)
                    || typedChar == '-'
                    || typedChar == '.'
                    || typedChar == 'E'
                    || typedChar == 'e'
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

    @Override
    public void updateScreen() {
        super.updateScreen();
        typeField.updateCursorCounter();
        textField.updateCursorCounter();
        String curType = rawTypeKey();
        if (!curType.equals(lastSyncedType)) {
            lastSyncedType = curType;
            if (!typeField.isFocused()) {
                typeField.setText(curType);
            }
        }
        if (isStringMode()) {
            String cur = currentStringValue();
            if (!cur.equals(lastSyncedString)) {
                lastSyncedString = cur;
                if (!textField.isFocused()) {
                    textField.setText(cur);
                }
            }
        } else {
            double cur = currentValue();
            if (cur != lastSyncedNumber) {
                lastSyncedNumber = cur;
                if (!textField.isFocused()) {
                    textField.setText(formatValue(cur));
                }
            }
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        var data = container.syncedData();
        String machine = boundMachineName(data.getString("SmartBoundId"), data.getString("SmartBoundMachine"));
        String header = data.getString("SmartHeader");
        String footer = data.getString("SmartFooter");
        String binding = machine.isEmpty()
                ? I18n.format("gui.smartinterface.notfound")
                : machine + " (" + data.getString("SmartBoundPos") + ")";
        String title = header.isEmpty() ? I18n.format("gui.smartinterface.header") : localize(header);
        drawLine(title, 5, 4, 164, 1F);
        drawLine(I18n.format("gui.smartinterface.type", displayTypeKey()), 6, 18, 88, 1F);
        drawLine(valueLine(data.getString("SmartValueFmt")), 6, 36, 88, 1F);
        drawLine(binding, 6, 52, 110, 0.8F);
        if (!footer.isEmpty()) {
            int y = 62;
            for (String line : fontRenderer.listFormattedStringToWidth(localize(footer), 148)) {
                drawLine(line, 6, y, 110, 0.73F);
                y += 9;
                if (y >= 80) {
                    break;
                }
            }
        }
    }

    private static String localize(String text) {
        return I18n.hasKey(text) ? I18n.format(text) : text;
    }

    private String valueLine(String format) {
        if (!format.isEmpty()) {
            Object value = isStringMode() ? currentStringValue() : (float) currentValue();
            try {
                String text = I18n.hasKey(format) ? I18n.format(format, value) : String.format(format, value);
                if (!text.startsWith("Format error: ")) {
                    return text;
                }
            } catch (IllegalFormatException ignored) {
            }
        }
        return I18n.format("gui.smartinterface.value", displayValue());
    }

    private void drawLine(String text, int x, int y, int width, float scale) {
        scale = Math.max(0.65F, Math.min(scale, width / (float) Math.max(1, fontRenderer.getStringWidth(text))));
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 0);
        GlStateManager.scale(scale, scale, 1);
        fontRenderer.drawStringWithShadow(fontRenderer.trimStringToWidth(text, (int) (width / scale)), 0, 0, 0xFFFFFF);
        GlStateManager.popMatrix();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_EMPTY_GUI);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
        typeField.drawTextBox();
        textField.drawTextBox();
    }
}
