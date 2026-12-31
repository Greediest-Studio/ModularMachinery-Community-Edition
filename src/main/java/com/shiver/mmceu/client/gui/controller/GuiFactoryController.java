package com.shiver.mmceu.client.gui.controller;

import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.ControllerDiagnosticModel;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

public final class GuiFactoryController extends GuiMachineController {
    private static final ResourceLocation TEXTURES_FACTORY =
            new ResourceLocation("mmceu", "textures/gui/guifactory.png");
    private static final ResourceLocation TEXTURES_FACTORY_ELEMENTS =
            new ResourceLocation("mmceu", "textures/gui/guifactoryelements.png");
    private static final ResourceLocation TEXTURES_TABS =
            new ResourceLocation("minecraft", "textures/gui/container/creative_inventory/tabs.png");

    private static final float QUEUE_FONT_SCALE = (float) GuiScrollableTextPanel.FONT_SCALE;
    private static final int MAX_PAGE_ELEMENTS = 6;
    private static final int CARD_W = 86, CARD_H = 32;
    private static final int QUEUE_X = 8, QUEUE_Y = 8;
    private static final int BAR_X = 94, BAR_TOP = 8, BAR_H = 197, BAR_W = 12, THUMB_H = 15;

    private ControllerDiagnosticModel displayed;
    private List<ControllerDiagnosticModel.SlotEntry> cards = Collections.emptyList();
    private int threadScroll;
    private boolean draggingQueueBar;

    public GuiFactoryController(ControllerContainer container) {
        super(container, 111);
        this.xSize = 280;
        this.ySize = 213;
    }

    @Override
    protected boolean isFactoryPanel() {
        return true;
    }

    static List<ControllerDiagnosticModel.SlotEntry> visibleCards(ControllerDiagnosticModel diag) {
        if (diag == null || diag.slotEntries.isEmpty()) {
            return Collections.emptyList();
        }
        List<ControllerDiagnosticModel.SlotEntry> result = new ArrayList<>();
        for (ControllerDiagnosticModel.SlotEntry slot : diag.slotEntries) {
            if (!slot.threadName.isEmpty() || slot.active) {
                result.add(slot);
            }
        }
        result.sort(Comparator.comparingInt(s -> !s.threadName.isEmpty() ? 0 : 1));
        return result;
    }

    static int maxScrollFor(List<ControllerDiagnosticModel.SlotEntry> slots) {
        return Math.max(0, slots.size() - MAX_PAGE_ELEMENTS);
    }

    static boolean showsProgress(ControllerDiagnosticModel.SlotEntry slot) {
        return slot.active && slot.durationTicks > 0;
    }

    private List<ControllerDiagnosticModel.SlotEntry> currentCards() {
        ControllerDiagnosticModel diag = activeDiagnostic();
        if (diag != displayed) {
            displayed = diag;
            cards = visibleCards(diag);
        }
        return cards;
    }

    @Override
    protected void drawPanelTooltip(int mouseX, int mouseY) {
        List<ControllerDiagnosticModel.SlotEntry> slots = currentCards();
        int x = mouseX - guiLeft - QUEUE_X, y = mouseY - guiTop - QUEUE_Y;
        int row = y / (CARD_H + 1);
        if (x >= 0
                && x < CARD_W
                && y >= 0
                && y % (CARD_H + 1) < CARD_H
                && row < MAX_PAGE_ELEMENTS
                && threadScroll + row < slots.size()) {
            ControllerDiagnosticModel.SlotEntry slot = slots.get(threadScroll + row);
            if (slot.active && slot.recipeId != null) {
                drawHoveringText(Collections.singletonList(slot.recipeId.toString()), mouseX, mouseY);
                return;
            }
        }
        super.drawPanelTooltip(mouseX, mouseY);
    }

    private int maxThreadScroll() {
        return maxScrollFor(currentCards());
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        if (controllerScrollHandled) {
            return;
        }
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int rx = Mouse.getEventX() * this.width / this.mc.displayWidth - guiLeft;
            int ry = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1 - guiTop;
            if (rx >= QUEUE_X && rx < BAR_X + BAR_W && ry >= BAR_TOP && ry < BAR_TOP + BAR_H) {
                int max = maxThreadScroll();
                if (max > 0) {
                    int delta = Math.max(-1, Math.min(1, -wheel));
                    threadScroll = Math.max(0, Math.min(max, threadScroll + delta));
                }
            }
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        if (!selector.isOpen()
                && !statusPanel.isDragging()
                && mouseButton == 0
                && updateQueueScrollFromMouse(mouseX, mouseY)) {
            draggingQueueBar = true;
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (draggingQueueBar && !statusPanel.isDragging() && clickedMouseButton == 0) {
            updateQueueScrollFromMouse(mouseX, mouseY);
            return;
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingQueueBar = false;
        super.mouseReleased(mouseX, mouseY, state);
    }

    private boolean updateQueueScrollFromMouse(int mouseX, int mouseY) {
        int max = maxThreadScroll();
        if (max <= 0) {
            return false;
        }
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        if (!draggingQueueBar && (rx < BAR_X || rx > BAR_X + BAR_W || ry < BAR_TOP || ry > BAR_TOP + BAR_H)) {
            return false;
        }
        float ratio = Math.max(0.0F, Math.min(1.0F, (ry - BAR_TOP) / (float) Math.max(1, BAR_H)));
        threadScroll = Math.round(ratio * max);
        return true;
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        drawRecipeQueue();
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
    }

    private void drawRecipeQueue() {
        List<ControllerDiagnosticModel.SlotEntry> slots = currentCards();
        int max = maxScrollFor(slots);
        threadScroll = Math.max(0, Math.min(threadScroll, max));

        int visible = Math.min(MAX_PAGE_ELEMENTS, slots.size() - threadScroll);
        for (int i = 0; i < visible; i++) {
            int y = QUEUE_Y + i * (CARD_H + 1);
            ControllerDiagnosticModel.SlotEntry slot = slots.get(threadScroll + i);
            boolean core = !slot.threadName.isEmpty();
            String name = core
                    ? (I18n.hasKey(slot.threadName) ? I18n.format(slot.threadName) : slot.threadName)
                    : I18n.format("gui.factory.thread", slot.slotIndex + 1);
            if (slot.parallelism > 1) {
                name += " (" + I18n.format("gui.controller.parallelism", slot.parallelism) + ")";
            }

            this.mc.getTextureManager().bindTexture(TEXTURES_FACTORY_ELEMENTS);
            if (core) {
                GlStateManager.color(0.7F, 0.9F, 1.0F, 1.0F);
            } else {
                GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            }
            this.drawTexturedModalRect(QUEUE_X, y, 0, 0, CARD_W, CARD_H);

            boolean crafting = slot.state == ExecutionSlotPool.SlotState.ACTIVE_TICK
                    || slot.state == ExecutionSlotPool.SlotState.TIMED_WAIT;
            boolean blocked = slot.state == ExecutionSlotPool.SlotState.OUTPUT_BLOCKED;
            float progress = blocked
                    ? 1.0F
                    : (slot.durationTicks <= 0
                            ? 0.0F
                            : Math.max(0.0F, Math.min(1.0F, (float) slot.elapsedTicks / (float) slot.durationTicks)));
            if (crafting || blocked) {
                if (crafting) {
                    GlStateManager.color(0.6F, 1.0F, 0.75F, 1.0F);
                } else {
                    GlStateManager.color(1.0F, 0.6F, 0.6F, 1.0F);
                }
                int fillW = Math.max(0, Math.min(CARD_W, (int) (CARD_W * progress)));
                if (fillW > 0) {
                    this.drawTexturedModalRect(QUEUE_X, y, 0, 0, fillW, CARD_H);
                }
            }

            GlStateManager.pushMatrix();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
            GlStateManager.translate(QUEUE_X + 3, y + 3, 0);
            GlStateManager.scale(QUEUE_FONT_SCALE, QUEUE_FONT_SCALE, 1);
            drawCardLine(name, 0);
            drawCardLine(I18n.format(ControllerDiagnosticModel.slotStateKey(slot.state)), 12);
            if (showsProgress(slot)) {
                drawCardLine(progressLine(slot), 24);
            }
            GlStateManager.popMatrix();
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    private void drawCardLine(String text, int y) {
        int width = (int) ((CARD_W - 6) / QUEUE_FONT_SCALE);
        float scale = Math.max(0.65F, Math.min(1F, width / (float) Math.max(1, fontRenderer.getStringWidth(text))));
        GlStateManager.pushMatrix();
        GlStateManager.translate(0, y, 0);
        GlStateManager.scale(scale, scale, 1);
        fontRenderer.drawString(fontRenderer.trimStringToWidth(text, (int) (width / scale)), 0, 0, 0x222222);
        GlStateManager.popMatrix();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        if (!drawCustomBackground(true)) {
            this.mc.getTextureManager().bindTexture(TEXTURES_FACTORY);
            Gui.drawModalRectWithCustomSizedTexture(
                    guiLeft, guiTop, 0, 0, this.xSize, this.ySize, this.xSize, this.ySize);
        }

        int max = maxThreadScroll();
        threadScroll = Math.max(0, Math.min(threadScroll, max));
        this.mc.getTextureManager().bindTexture(TEXTURES_TABS);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        if (max == 0) {
            this.drawTexturedModalRect(guiLeft + BAR_X, guiTop + BAR_TOP, 232 + BAR_W, 0, BAR_W, THUMB_H);
        } else {
            int offset = threadScroll * (BAR_H - THUMB_H) / max;
            this.drawTexturedModalRect(guiLeft + BAR_X, guiTop + BAR_TOP + offset, 232, 0, BAR_W, THUMB_H);
        }
    }
}
