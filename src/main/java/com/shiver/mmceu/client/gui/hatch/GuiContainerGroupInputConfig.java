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
import org.lwjgl.input.Keyboard;

public final class GuiContainerGroupInputConfig extends GuiContainerBase<HatchContainer> {
    private GuiTextField textField;
    private GuiButton toggleIsolation;
    private int lastSynced = -1;
    private boolean lastIsolated;
    private final boolean hasItemSlots;

    public GuiContainerGroupInputConfig(HatchContainer container) {
        this(container, container.hatchItemSlots() > 0);
    }

    public GuiContainerGroupInputConfig(HatchContainer container, boolean showItemSlots) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        int slots = showItemSlots ? Math.min(9, container.hatchItemSlots()) : 0;
        this.hasItemSlots = slots > 0;
        if (hasItemSlots) {
            int[][] coords = new int[slots][2];
            for (int i = 0; i < slots; i++) {
                coords[i][0] = 8 + i * 18;
                coords[i][1] = 58;
            }
            container.positionOriginal(coords, 0, 8, 84);
        } else {
            container.positionOriginal(null, 0, 8, 84);
        }
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        lastSynced = currentGroupId();
        lastIsolated = currentIsolated();
        if (hasItemSlots) {
            textField = new GuiTextField(0, fontRenderer, guiLeft + 52, guiTop + 20, 62, 12);
            toggleIsolation =
                    addButton(new GuiButton(1, guiLeft + 118, guiTop + 17, 52, 18, isolationLabel(lastIsolated)));
        } else {
            textField = new GuiTextField(0, fontRenderer, guiLeft + 73, guiTop + 48, 95, 10);
            toggleIsolation =
                    addButton(new GuiButton(1, guiLeft + 119, guiTop + 60, 50, 20, isolationLabel(lastIsolated)));
        }
        textField.setMaxStringLength(10);
        textField.setText(Integer.toString(lastSynced));
        setEditable(lastIsolated);
    }

    private void setEditable(boolean enabled) {
        textField.setEnabled(enabled);
        if (!enabled) {
            textField.setFocused(false);
            textField.setText(Integer.toString(currentGroupId()));
        }
    }

    private static String isolationLabel(boolean isolated) {
        return I18n.format(isolated ? "gui.groupinputconfig.close" : "gui.groupinputconfig.enable");
    }

    private int currentGroupId() {
        return Math.max(0, container.syncedData().getInteger("GroupId"));
    }

    private boolean currentIsolated() {
        return container.syncedData().getBoolean("GroupIsolated");
    }

    private void commitField() {
        if (!currentIsolated()) {
            return;
        }
        try {
            long parsed = Long.parseLong(textField.getText().trim());
            int next = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, parsed));
            MMCEUNetwork.CHANNEL.sendToServer(
                    new HatchAction(container.windowId, HatchAction.Kind.CONTROL, 1, next, ItemStack.EMPTY));
        } catch (NumberFormatException ignored) {
            textField.setText(Integer.toString(currentGroupId()));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id == 1) {
            boolean next = !currentIsolated();
            toggleIsolation.displayString = isolationLabel(next);
            MMCEUNetwork.CHANNEL.sendToServer(
                    new HatchAction(container.windowId, HatchAction.Kind.CONTROL, 3, next ? 1 : 0, ItemStack.EMPTY));
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        boolean focusedBefore = textField.isFocused();
        if (currentIsolated() && textField.mouseClicked(mouseX, mouseY, mouseButton)) {
            return;
        }
        if (focusedBefore) {
            commitField();
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (currentIsolated() && textField.isFocused()) {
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

    @Override
    public void updateScreen() {
        super.updateScreen();
        textField.updateCursorCounter();
        int cur = currentGroupId();
        if (cur != lastSynced) {
            lastSynced = cur;
            if (!textField.isFocused()) {
                textField.setText(Integer.toString(cur));
            }
        }
        boolean iso = currentIsolated();
        if (iso != lastIsolated) {
            lastIsolated = iso;
            setEditable(iso);
            if (toggleIsolation != null) {
                toggleIsolation.displayString = isolationLabel(iso);
            }
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawStringWithShadow(I18n.format("gui.groupinputconfig.title"), 4, 4, 0xFFFFFF);
        if (hasItemSlots) {
            fontRenderer.drawStringWithShadow(I18n.format("gui.groupinputconfig.value"), 6, 22, 0xFFFFFF);
            GlStateManager.pushMatrix();
            GlStateManager.scale(0.75F, 0.75F, 1.0F);
            String tip =
                    fontRenderer.trimStringToWidth(I18n.format("gui.groupinputconfig.tooltip"), (int) (164 / 0.75F));
            fontRenderer.drawStringWithShadow(tip, (int) (6 / 0.75F), (int) (40 / 0.75F), 0xE0E0E0);
            GlStateManager.popMatrix();
        } else {
            fontRenderer.drawStringWithShadow(I18n.format("gui.groupinputconfig.tooltip"), 6, 24, 0xFFFFFF);
            fontRenderer.drawStringWithShadow(I18n.format("gui.groupinputconfig.value"), 6, 49, 0xFFFFFF);
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_EMPTY_GUI);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
        if (hasItemSlots) {
            for (int i = 0; i < Math.min(9, container.hatchItemSlots()); i++) {
                int sx = guiLeft + 7 + i * 18;
                int sy = guiTop + 57;
                drawRect(sx, sy, sx + 18, sy + 18, 0xFF373737);
                drawRect(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF8B8B8B);
            }
        }
        textField.drawTextBox();
    }
}
