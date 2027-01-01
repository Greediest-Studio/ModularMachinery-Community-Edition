package com.shiver.mmceu.client.gui.controller;

import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.ControllerDiagnosticModel;
import com.shiver.mmceu.client.renderer.geo.GeckoSupport;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktControllerAction;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.mode.ModeState;
import com.shiver.mmceu.structure.spec.MachineMeta;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.client.config.GuiUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

final class GuiControllerModeSelector {
    private static final int BUTTON_SIZE = 18;
    private static final int BUTTON_STEP = 20;
    private static final int MAX_BUTTONS = 4;
    private static final int ROW_HEIGHT = 18;
    private static final int HEADER_HEIGHT = 20;
    private static final int MAX_ROWS = 6;
    private static final int REDSTONE_COLUMNS = 4;
    private static final int REDSTONE_CELL_WIDTH = 32;

    private final ControllerContainer container;
    private final GuiButton button = new GuiButton(0, 0, 0, BUTTON_SIZE, BUTTON_SIZE, "");
    private final GuiButton settingsButton = new GuiButton(1, 0, 0, BUTTON_SIZE, BUTTON_SIZE, "");
    private final GuiButton redstoneButton = new GuiButton(2, 0, 0, BUTTON_SIZE, BUTTON_SIZE, "");
    private final ItemStack redstoneIcon = new ItemStack(Items.REDSTONE);
    private final Runnable project;
    private MachineMeta meta;
    private ModeState modes;
    private final List<Integer> types = new ArrayList<>();
    private Integer openedType;
    private GuiButton openControl;
    private int buttonX;
    private int buttonBottomY;
    private int buttonScroll;
    private int modeScroll;
    private int popupX;
    private int popupY;
    private int popupWidth;
    private int popupHeight;
    private int visibleRows;

    public GuiControllerModeSelector(ControllerContainer container, Runnable project) {
        this.project = project;
        this.container = container;
    }

    public void draw(int guiLeft, int guiTop, int guiWidth, int screenWidth, int screenHeight, int mouseX, int mouseY) {
        buttonX = guiLeft + guiWidth - 26;
        settingsButton.x = buttonX;
        settingsButton.y = guiTop + 106;
        redstoneButton.x = buttonX;
        redstoneButton.y = settingsButton.y - BUTTON_STEP;
        buttonBottomY = redstoneButton.y - BUTTON_STEP;
        refreshTypes();
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer font = mc.fontRenderer;

        GlStateManager.disableLighting();
        GlStateManager.pushMatrix();
        GlStateManager.translate(0, 0, 300);
        settingsButton.drawButton(mc, mouseX, mouseY, 0);
        drawGear(settingsButton.x + 9, settingsButton.y + 9, 0xFFE0E3E6);
        redstoneButton.drawButton(mc, mouseX, mouseY, 0);
        mc.getRenderItem().renderItemIntoGUI(redstoneIcon, redstoneButton.x + 1, redstoneButton.y + 1);
        GlStateManager.disableLighting();
        for (int i = buttonScroll; i < Math.min(types.size(), buttonScroll + MAX_BUTTONS); i++) {
            button.x = buttonX;
            button.y = buttonY(i);
            button.enabled = canSelect();
            button.drawButton(mc, mouseX, mouseY, 0);
            drawModeSwitch(button.x + 9, button.y + 9, button.enabled ? 0xFFE0E3E6 : 0xFF777777);
            if (types.size() > 1) {
                String number = Integer.toString(i + 1);
                GlStateManager.pushMatrix();
                GlStateManager.translate(button.x + 17 - font.getStringWidth(number) * 0.75F, button.y + 11, 1);
                GlStateManager.scale(0.75F, 0.75F, 1);
                font.drawStringWithShadow(number, 0, 0, button.enabled ? 0xFFFFFF : 0xAAAAAA);
                GlStateManager.popMatrix();
            }
        }
        if (openControl == redstoneButton) {
            drawRedstonePopup(font, screenHeight, mouseX, mouseY);
        } else if (openControl == settingsButton) {
            drawSettingsPopup(font, screenWidth, screenHeight, mouseX, mouseY);
        } else if (openedType != null) {
            drawPopup(font, screenWidth, screenHeight, mouseX, mouseY);
        }
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.popMatrix();
        GlStateManager.enableLighting();

        if (!isOpen()) {
            int hovered = hoveredButton(mouseX, mouseY);
            GuiButton control = hoveredControl(mouseX, mouseY);
            if (control != null) {
                GuiUtils.drawHoveringText(
                        control == redstoneButton
                                ? redstoneTooltip()
                                : Collections.singletonList(I18n.format("gui.controller.settings")),
                        mouseX,
                        mouseY,
                        screenWidth,
                        screenHeight,
                        -1,
                        font);
            } else if (hovered >= 0) {
                GuiUtils.drawHoveringText(
                        tooltip(types.get(hovered)), mouseX, mouseY, screenWidth, screenHeight, -1, font);
            }
        }
    }

    private void refreshTypes() {
        TileController tile = container.controller();
        MachineMeta next = tile.structure() == null || tile.structure().definition == null
                ? null
                : tile.structure().definition.meta;
        if (meta != next) {
            close();
            meta = next;
            modes = meta == null ? null : tile.modes();
            types.clear();
            if (meta != null && !meta.modes.isEmpty()) {
                for (int i = 0; i < modes.groupCount(); i++) {
                    if (meta.modeButton(modes.groupName(i)).visible) {
                        types.add(i);
                    }
                }
            }
            buttonScroll = 0;
        }
        if (openedType != null && !canSelect()) {
            close();
        }
    }

    private boolean canSelect() {
        return meta != null && container.controller().structure().structureState() == StructureState.FORMED;
    }

    private String selected(int group) {
        ControllerDiagnosticModel snapshot = container.diagnostic;
        if (snapshot != null && meta.id.equals(snapshot.machine) && group < snapshot.selectedModes.size()) {
            return snapshot.selectedModes.get(group);
        }
        return modes.current(group).id;
    }

    private static String localize(String key) {
        return I18n.hasKey(key) ? I18n.format(key) : key;
    }

    private String label(String id) {
        return localize(meta.modeLabels.getOrDefault(id, id));
    }

    private List<String> tooltip(int group) {
        MachineMeta.ModeButton config = meta.modeButton(modes.groupName(group));
        String name = canSelect() ? label(selected(group)) : I18n.format("gui.controller.mode.unavailable");
        List<String> lines = new ArrayList<>();
        if (config.tooltip != null && !config.tooltip.isEmpty()) {
            lines.add(localize(config.tooltip));
        }
        String current = config.currentModeTooltip;
        if (current != null && !current.isEmpty()) {
            lines.add(I18n.hasKey(current) ? I18n.format(current, name) : current.replace("%s", name));
        }
        if (!canSelect()) {
            lines.add("§c" + I18n.format("gui.controller.status.missing_structure"));
        }
        return lines;
    }

    private void drawPopup(FontRenderer font, int screenWidth, int screenHeight, int mouseX, int mouseY) {
        List<Integer> options = modes.groupOptions(openedType);
        String title = I18n.format("gui.controller.mode.title", localize(modes.groupName(openedType)))
                .trim();
        popupWidth = Math.max(112, font.getStringWidth(title) + 12);
        for (int index : options) {
            popupWidth = Math.max(popupWidth, font.getStringWidth(label(meta.modes.get(index))) + 26);
        }
        popupWidth = Math.min(popupWidth, Math.min(180, screenWidth - 8));
        visibleRows = Math.min(options.size(), Math.max(1, Math.min(MAX_ROWS, (screenHeight - 44) / ROW_HEIGHT)));
        modeScroll = MathHelper.clamp(modeScroll, 0, options.size() - visibleRows);
        boolean scrolling = options.size() > visibleRows;
        popupHeight = HEADER_HEIGHT + visibleRows * ROW_HEIGHT + (scrolling ? 15 : 4);
        drawPopupBackground(font, title, buttonY(types.indexOf(openedType)), screenHeight);
        String current = selected(openedType);
        for (int row = 0; row < visibleRows; row++) {
            String id = meta.modes.get(options.get(modeScroll + row));
            drawPopupRow(font, row, label(id), current.equals(id), mouseX, mouseY);
        }
        if (scrolling) {
            String page = (modeScroll + 1) + "-" + (modeScroll + visibleRows) + " / " + options.size();
            font.drawStringWithShadow(
                    page, popupX + popupWidth - font.getStringWidth(page) - 5, popupY + popupHeight - 12, 0xAAAAAA);
        }
    }

    private List<String> redstoneTooltip() {
        int level = container.controller().shutdownThreshold();
        List<String> lines = new ArrayList<>();
        lines.add(I18n.format("gui.controller.redstone"));
        if (level == 0) {
            lines.add(I18n.format("message.mmceu.controller.threshold.off"));
        } else {
            lines.add(I18n.format("gui.controller.redstone.pause", level));
        }
        return lines;
    }

    private void drawRedstonePopup(FontRenderer font, int screenHeight, int mouseX, int mouseY) {
        visibleRows = 16 / REDSTONE_COLUMNS;
        popupWidth = REDSTONE_COLUMNS * REDSTONE_CELL_WIDTH + 6;
        popupHeight = HEADER_HEIGHT + visibleRows * ROW_HEIGHT + 4;
        drawPopupBackground(font, I18n.format("gui.controller.redstone"), redstoneButton.y, screenHeight);
        int current = container.controller().shutdownThreshold();
        int hovered = redstoneLevelAt(mouseX - popupX - 3, mouseY - popupY - HEADER_HEIGHT);
        for (int level = 0; level <= 15; level++) {
            int x = popupX + 3 + level % REDSTONE_COLUMNS * REDSTONE_CELL_WIDTH;
            int y = popupY + HEADER_HEIGHT + level / REDSTONE_COLUMNS * ROW_HEIGHT;
            boolean selected = level == current;
            int color = level == hovered ? 0xFF454D5A : selected ? 0xFF304C3E : 0xFF252A32;
            Gui.drawRect(x, y, x + REDSTONE_CELL_WIDTH - 1, y + ROW_HEIGHT - 1, color);
            String label = level == 0 ? I18n.format("gui.controller.settings.disabled") : Integer.toString(level);
            font.drawStringWithShadow(
                    label,
                    x + (REDSTONE_CELL_WIDTH - font.getStringWidth(label)) / 2,
                    y + 5,
                    selected ? 0xA5FFC0 : 0xFFFFFF);
        }
    }

    static int redstoneLevelAt(int x, int y) {
        if (!contains(x, y, 0, 0, REDSTONE_COLUMNS * REDSTONE_CELL_WIDTH, (16 / REDSTONE_COLUMNS) * ROW_HEIGHT)
                || x % REDSTONE_CELL_WIDTH == REDSTONE_CELL_WIDTH - 1
                || y % ROW_HEIGHT == ROW_HEIGHT - 1) {
            return -1;
        }
        return y / ROW_HEIGHT * REDSTONE_COLUMNS + x / REDSTONE_CELL_WIDTH;
    }

    private boolean hasGeoModel() {
        return meta != null
                && container.controller().structure().definition.visual.modelId != null
                && GeckoSupport.available();
    }

    private void drawSettingsPopup(FontRenderer font, int screenWidth, int screenHeight, int mouseX, int mouseY) {
        String title = I18n.format("gui.controller.settings");
        String refresh = I18n.format("gui.controller.settings.refresh");
        String projectLabel = I18n.format("gui.preview.button.project");
        boolean enabled = container.controller().modelEnabled();
        String geoModel = I18n.format(
                "gui.controller.settings.geo_model",
                I18n.format(enabled ? "gui.controller.settings.enabled" : "gui.controller.settings.disabled"));
        boolean showGeoModel = hasGeoModel();
        popupWidth = Math.max(112, Math.max(font.getStringWidth(title) + 12, font.getStringWidth(refresh) + 26));
        popupWidth = Math.max(popupWidth, font.getStringWidth(projectLabel) + 26);
        if (showGeoModel) {
            popupWidth = Math.max(popupWidth, font.getStringWidth(geoModel) + 26);
        }
        popupWidth = Math.min(popupWidth, Math.min(180, screenWidth - 8));
        visibleRows = showGeoModel ? 3 : 2;
        popupHeight = HEADER_HEIGHT + visibleRows * ROW_HEIGHT + 4;
        drawPopupBackground(font, title, settingsButton.y, screenHeight);
        drawPopupRow(font, 0, refresh, false, mouseX, mouseY);
        drawPopupRow(font, 1, projectLabel, false, mouseX, mouseY);
        if (showGeoModel) {
            drawPopupRow(font, 2, geoModel, enabled, mouseX, mouseY);
        }
    }

    private void drawPopupBackground(FontRenderer font, String title, int anchorY, int screenHeight) {
        popupX = Math.max(4, buttonX - popupWidth - 4);
        popupY = MathHelper.clamp(anchorY + BUTTON_SIZE - popupHeight, 4, Math.max(4, screenHeight - popupHeight - 4));
        Gui.drawRect(popupX - 1, popupY - 1, popupX + popupWidth + 1, popupY + popupHeight + 1, 0xFF92979F);
        Gui.drawRect(popupX, popupY, popupX + popupWidth, popupY + popupHeight, 0xFF171A20);
        font.drawStringWithShadow(font.trimStringToWidth(title, popupWidth - 10), popupX + 5, popupY + 6, 0xFFFFFF);
    }

    private void drawPopupRow(FontRenderer font, int row, String text, boolean selected, int mouseX, int mouseY) {
        int y = popupY + HEADER_HEIGHT + row * ROW_HEIGHT;
        boolean hovered = contains(mouseX, mouseY, popupX + 3, y, popupWidth - 6, ROW_HEIGHT - 1);
        int color = hovered ? 0xFF454D5A : selected ? 0xFF304C3E : 0xFF252A32;
        Gui.drawRect(popupX + 3, y, popupX + popupWidth - 3, y + ROW_HEIGHT - 1, color);
        if (selected) {
            font.drawStringWithShadow(">", popupX + 6, y + 5, 0x80FFAA);
        }
        font.drawStringWithShadow(
                font.trimStringToWidth(text, popupWidth - 24), popupX + 16, y + 5, selected ? 0xA5FFC0 : 0xFFFFFF);
    }

    public boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        refreshTypes();
        GuiButton control = hoveredControl(mouseX, mouseY);
        if (control != null) {
            if (mouseButton == 0) {
                boolean open = openControl != control;
                close();
                if (open) openControl = control;
                control.playPressSound(Minecraft.getMinecraft().getSoundHandler());
            }
            return true;
        }
        int hovered = hoveredButton(mouseX, mouseY);
        if (hovered >= 0) {
            if (mouseButton == 0 && canSelect()) {
                Integer type = types.get(hovered);
                boolean open = !type.equals(openedType);
                close();
                openedType = open ? type : null;
                button.playPressSound(Minecraft.getMinecraft().getSoundHandler());
            }
            return true;
        }
        if (!isOpen()) {
            return false;
        }
        if (visibleRows == 0 || !contains(mouseX, mouseY, popupX, popupY, popupWidth, popupHeight)) {
            close();
            return true;
        }
        if (mouseButton == 0
                && contains(
                        mouseX, mouseY, popupX + 3, popupY + HEADER_HEIGHT, popupWidth - 6, visibleRows * ROW_HEIGHT)) {
            int index = modeScroll + (mouseY - popupY - HEADER_HEIGHT) / ROW_HEIGHT;
            if (openControl == redstoneButton) {
                int level = redstoneLevelAt(mouseX - popupX - 3, mouseY - popupY - HEADER_HEIGHT);
                if (level < 0) return true;
                send(PktControllerAction.redstoneAction(level));
            } else if (openControl == settingsButton) {
                if (index == 0) {
                    send(PktControllerAction.REFRESH);
                } else if (index == 1) {
                    project.run();
                } else if (index == 2 && hasGeoModel()) {
                    send(PktControllerAction.TOGGLE_MODEL);
                }
            } else {
                List<Integer> options = modes.groupOptions(openedType);
                if (index < options.size()) {
                    send(options.get(index));
                }
            }
            button.playPressSound(Minecraft.getMinecraft().getSoundHandler());
            close();
        }
        return true;
    }

    private void send(int action) {
        MMCEUNetwork.CHANNEL.sendToServer(
                new PktControllerAction(container.controller().getPos(), action));
    }

    Rectangle popupBounds() {
        return isOpen() && visibleRows > 0
                ? new Rectangle(popupX - 1, popupY - 1, popupWidth + 2, popupHeight + 2)
                : null;
    }

    public boolean mouseScrolled(int mouseX, int mouseY, int wheel) {
        if (wheel == 0) {
            return false;
        }
        int step = wheel > 0 ? -1 : 1;
        if (openControl != null) {
            return true;
        }
        if (isOpen()) {
            modeScroll = MathHelper.clamp(
                    modeScroll + step,
                    0,
                    Math.max(0, modes.groupOptions(openedType).size() - visibleRows));
            return true;
        }
        if (isMouseOverModeButtons(mouseX, mouseY)) {
            buttonScroll = MathHelper.clamp(buttonScroll + step, 0, Math.max(0, types.size() - MAX_BUTTONS));
            return true;
        }
        return false;
    }

    public boolean keyTyped(int keyCode) {
        if (!isOpen()) {
            return false;
        }
        if (keyCode == Keyboard.KEY_ESCAPE) {
            close();
        }
        return true;
    }

    public boolean isOpen() {
        return openControl != null || openedType != null;
    }

    public void close() {
        visibleRows = 0;
        openControl = null;
        openedType = null;
        modeScroll = 0;
    }

    public boolean isMouseOverButtons(int mouseX, int mouseY) {
        return hoveredControl(mouseX, mouseY) != null || isMouseOverModeButtons(mouseX, mouseY);
    }

    private GuiButton hoveredControl(int mouseX, int mouseY) {
        if (contains(mouseX, mouseY, redstoneButton.x, redstoneButton.y, BUTTON_SIZE, BUTTON_SIZE))
            return redstoneButton;
        if (contains(mouseX, mouseY, settingsButton.x, settingsButton.y, BUTTON_SIZE, BUTTON_SIZE))
            return settingsButton;
        return null;
    }

    private boolean isMouseOverModeButtons(int mouseX, int mouseY) {
        int count = Math.min(MAX_BUTTONS, types.size());
        return count > 0
                && contains(
                        mouseX,
                        mouseY,
                        buttonX,
                        buttonBottomY - (count - 1) * BUTTON_STEP,
                        BUTTON_SIZE,
                        (count - 1) * BUTTON_STEP + BUTTON_SIZE);
    }

    private int hoveredButton(int mouseX, int mouseY) {
        for (int i = buttonScroll; i < Math.min(types.size(), buttonScroll + MAX_BUTTONS); i++) {
            if (contains(mouseX, mouseY, buttonX, buttonY(i), BUTTON_SIZE, BUTTON_SIZE)) {
                return i;
            }
        }
        return -1;
    }

    private int buttonY(int index) {
        int visibleButtons = Math.min(MAX_BUTTONS, types.size() - buttonScroll);
        return buttonBottomY - (visibleButtons - 1 - (index - buttonScroll)) * BUTTON_STEP;
    }

    private static boolean contains(int mouseX, int mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    private static void drawGear(int x, int y, int color) {
        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
        BufferBuilder buffer = Tessellator.getInstance().getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int i = 0; i < 32; i++) {
            double angle = Math.PI * (i - 0.5) / 16;
            double nextAngle = Math.PI * (i + 0.5) / 16;
            double radius = i % 4 < 2 ? 6 : 4.5;
            double nextRadius = (i + 1) % 4 < 2 ? 6 : 4.5;
            radialVertex(buffer, x, y, angle, 2.2, color);
            radialVertex(buffer, x, y, nextAngle, 2.2, color);
            radialVertex(buffer, x, y, nextAngle, nextRadius, color);
            radialVertex(buffer, x, y, angle, radius, color);
        }
        Tessellator.getInstance().draw();
        GlStateManager.enableTexture2D();
    }

    private static void drawModeSwitch(int x, int y, int color) {
        for (int row = 0; row < 3; row++) {
            int lineY = y - 5 + row * 4;
            Gui.drawRect(x - 5, lineY, x + 6, lineY + 1, color);
        }
        Gui.drawRect(x - 4, y - 6, x - 1, y - 3, color);
        Gui.drawRect(x + 2, y - 2, x + 5, y + 1, color);
        Gui.drawRect(x - 1, y + 2, x + 2, y + 5, color);
    }

    private static void radialVertex(BufferBuilder buffer, int x, int y, double angle, double radius, int color) {
        iconVertex(buffer, x + Math.cos(angle) * radius, y + Math.sin(angle) * radius, color);
    }

    private static void iconVertex(BufferBuilder buffer, double x, double y, int color) {
        buffer.pos(x, y, 0)
                .color((color >> 16) & 255, (color >> 8) & 255, color & 255, (color >>> 24) & 255)
                .endVertex();
    }
}
