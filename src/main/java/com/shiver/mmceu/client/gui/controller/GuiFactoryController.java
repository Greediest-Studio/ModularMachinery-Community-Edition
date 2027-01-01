package com.shiver.mmceu.client.gui.controller;

import com.shiver.mmceu.api.event.MachineEventType;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.ControllerDiagnosticModel;
import com.shiver.mmceu.client.gui.hatch.GuiContainerBase;
import com.shiver.mmceu.client.gui.hatch.PreviewMachineBridge;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.I18n;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Loader;
import org.lwjgl.input.Mouse;

public final class GuiFactoryController extends GuiContainerBase<ControllerContainer> {
    interface StatusSink {
        void addLine(String text);

        void addParagraphSpacing();
    }

    private static final ResourceLocation TEXTURES_FACTORY =
            new ResourceLocation("mmceu", "textures/gui/guifactory.png");
    private static final ResourceLocation TEXTURES_FACTORY_ELEMENTS =
            new ResourceLocation("mmceu", "textures/gui/guifactoryelements.png");
    private static final ResourceLocation TEXTURES_TABS =
            new ResourceLocation("minecraft", "textures/gui/container/creative_inventory/tabs.png");

    private static final int PANEL_X = 111, PANEL_Y = 7, PANEL_W = 136, PANEL_H = 116;
    private static final float QUEUE_FONT_SCALE = (float) GuiScrollableTextPanel.FONT_SCALE;
    private static final int MAX_PAGE_ELEMENTS = 6;
    private static final int CARD_W = 86, CARD_H = 32;
    private static final int QUEUE_X = 8, QUEUE_Y = 8;
    private static final int BAR_X = 94, BAR_TOP = 8, BAR_H = 197, BAR_W = 12, THUMB_H = 15;

    private final GuiScrollableTextPanel statusPanel;
    private final GuiControllerModeSelector selector;
    private boolean selectorPressed;
    private ControllerDiagnosticModel displayed;
    private List<ControllerDiagnosticModel.SlotEntry> cards = Collections.emptyList();
    private int threadScroll;
    private boolean draggingQueueBar;

    public GuiFactoryController(ControllerContainer container) {
        super(container);
        selector = new GuiControllerModeSelector(container, this::projectOrHighlight);
        statusPanel = new GuiScrollableTextPanel(PANEL_X, PANEL_Y, PANEL_W, PANEL_H);
        this.xSize = 280;
        this.ySize = 213;
    }

    @Override
    public void initGui() {
        super.initGui();
        selector.close();
        statusPanel.resetScroll();
        selectorPressed = false;
    }

    public Rectangle popupBounds() {
        return selector.popupBounds();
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

    private ControllerDiagnosticModel activeDiagnostic() {
        return container.controller().structure() == null ? null : container.diagnostic;
    }

    private List<ControllerDiagnosticModel.SlotEntry> currentCards() {
        ControllerDiagnosticModel diag = activeDiagnostic();
        if (diag != displayed) {
            displayed = diag;
            cards = visibleCards(diag);
        }
        return cards;
    }

    private void projectOrHighlight() {
        ControllerDiagnosticModel diag = activeDiagnostic();
        if (diag != null && diag.canHighlight()) {
            diag.highlight((pos, machine, facing, faults) -> {
                if (faults.totalFaults > 0) {
                    WorldPreviewManager.INSTANCE.applyServerDiagnostic(pos, machine, facing, faults);
                } else {
                    MachineDefinition def = PreviewMachineBridge.resolve(machine);
                    if (def != null) {
                        WorldPreviewManager.INSTANCE.projectOrSnapToController(def, pos);
                    }
                }
                mc.player.closeScreen();
            });
            return;
        }
        TileController tile = container.controller();
        if (tile.structure() != null && tile.structure().definition != null) {
            WorldPreviewManager.INSTANCE.projectOrSnapToController(tile.structure().definition, tile.getPos());
            mc.player.closeScreen();
        }
    }

    private int maxThreadScroll() {
        return maxScrollFor(currentCards());
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int rx = Mouse.getEventX() * this.width / this.mc.displayWidth - guiLeft;
        int ry = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1 - guiTop;
        int wheel = Mouse.getEventDWheel();
        if (selector.mouseScrolled(rx + guiLeft, ry + guiTop, wheel) || statusPanel.mouseScrolled(rx, ry, wheel)) {
            return;
        }
        if (wheel != 0 && rx >= QUEUE_X && rx < BAR_X + BAR_W && ry >= BAR_TOP && ry < BAR_TOP + BAR_H) {
            int max = maxThreadScroll();
            if (max > 0) {
                int delta = Math.max(-1, Math.min(1, -wheel));
                threadScroll = Math.max(0, Math.min(max, threadScroll + delta));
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
        selectorPressed = selector.mouseClicked(mouseX, mouseY, mouseButton);
        if (!selectorPressed
                && !selector.isOpen()
                && statusPanel.mouseClicked(mouseX - guiLeft, mouseY - guiTop, mouseButton)) {
            return;
        }
        if (!selectorPressed) {
            super.mouseClicked(mouseX, mouseY, mouseButton);
        }
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (draggingQueueBar && !statusPanel.isDragging() && clickedMouseButton == 0) {
            updateQueueScrollFromMouse(mouseX, mouseY);
            return;
        }
        if (!selectorPressed && !selector.isOpen()) {
            if (statusPanel.mouseDragged(mouseY - guiTop, clickedMouseButton)) {
                return;
            }
            super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
        }
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        draggingQueueBar = false;
        if (statusPanel.mouseReleased(state)) {
            return;
        }
        if (!selectorPressed && !selector.isOpen()) {
            super.mouseReleased(mouseX, mouseY, state);
        }
        selectorPressed = false;
    }

    @Override
    protected void keyTyped(char typed, int key) throws IOException {
        if (!selector.keyTyped(key)) {
            super.keyTyped(typed, key);
        }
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

    private boolean drawCustomBackground() {
        TileController tile = container.controller();
        MachineDefinition machine = tile.structure() != null ? tile.structure().definition : null;
        if (machine == null || machine.visual.factoryGuiBackground == null) {
            return false;
        }
        ResourceLocation background = machine.visual.factoryGuiBackground;
        TextureManager textures = mc.getTextureManager();
        textures.bindTexture(background);
        if (textures.getTexture(background) == TextureUtil.MISSING_TEXTURE) {
            return false;
        }
        Gui.drawModalRectWithCustomSizedTexture(guiLeft, guiTop, 0, 0, this.xSize, this.ySize, this.xSize, this.ySize);
        return true;
    }

    private void populateStatusPanel(StatusSink sink) {
        TileController tile = container.controller();
        ControllerDiagnosticModel diag = activeDiagnostic();
        boolean formed = tile.structure() != null
                && tile.structure().definition != null
                && tile.structure().structureState() == StructureState.FORMED;
        String machineName = formed ? tile.structure().definition.meta.localizedName() : "";
        List<String> extraInfo = formed && Loader.isModLoaded("crafttweaker")
                ? CraftTweakerGuiHook.collectExtraInfo(tile)
                : Collections.emptyList();
        populatePanel(sink, formed, machineName, extraInfo, tile.state(), diag, I18n::format);
    }

    static void populatePanel(
            StatusSink sink,
            boolean formed,
            String machineName,
            List<String> extraInfo,
            MachineState fallbackState,
            ControllerDiagnosticModel diag,
            ControllerDiagnosticModel.Translator tr) {
        MachineState state = diag == null ? fallbackState : diag.state;
        if (state == MachineState.REDSTONE_DISABLED) {
            sink.addLine("§c" + tr.format(ControllerDiagnosticModel.stateKey(state)));
            return;
        }
        if (formed) {
            sink.addLine(tr.format("gui.controller.structure", ""));
            sink.addLine(machineName);
            if (extraInfo != null && !extraInfo.isEmpty()) {
                sink.addParagraphSpacing();
                for (String line : extraInfo) {
                    sink.addLine(line);
                }
            }
        } else {
            sink.addLine(tr.format("gui.controller.structure", tr.format("gui.controller.structure.none")));
        }
        sink.addParagraphSpacing();
        if (!formed) {
            sink.addLine(tr.format("gui.controller.status"));
            sink.addLine(resolveStatusText(false, state, diag, tr));
            if (diag != null) {
                if (diag.diagnostic.totalFaults > 0) {
                    sink.addParagraphSpacing();
                    sink.addLine(tr.format("gui.diagnostic.faults", diag.diagnostic.totalFaults));
                }
                sink.addParagraphSpacing();
                sink.addLine(timingLine(diag, tr));
            }
            return;
        }
        if (diag == null) {
            sink.addLine(tr.format("gui.controller.status"));
            sink.addLine(resolveStatusText(true, state, null, tr));
            return;
        }
        int running = 0, ordinary = 0;
        long parallel = 0;
        boolean anyActive = false;
        boolean anyOutputBlocked = state == MachineState.OUTPUT_BLOCKED;
        for (ControllerDiagnosticModel.SlotEntry slot : diag.slotEntries) {
            if (slot.threadName.isEmpty()) {
                ordinary++;
                if (slot.active) {
                    running++;
                }
            }
            if (slot.active) {
                anyActive = true;
                parallel += slot.parallelism;
            }
            anyOutputBlocked |= slot.state == ExecutionSlotPool.SlotState.OUTPUT_BLOCKED;
        }
        boolean hasIdleThread = ordinary > 0 ? running < ordinary : !anyActive;
        boolean hasBlockingFault = anyOutputBlocked || (diag.reason != null && diag.reason != BlockingReason.NONE);
        if (hasIdleThread || hasBlockingFault) {
            sink.addLine(tr.format("gui.controller.status"));
            sink.addLine(resolveStatusText(true, state, diag, tr));
            sink.addParagraphSpacing();
        }
        boolean addedStats = false;
        if (ordinary > 0) {
            sink.addLine(tr.format("gui.factory.threads", running, ordinary));
            addedStats = true;
        }
        if (diag.maxParallelism > 1 && parallel > 1) {
            sink.addLine(tr.format("gui.controller.parallelism", parallel));
            sink.addLine(tr.format("gui.controller.max_parallelism", diag.maxParallelism));
            addedStats = true;
        }
        if (diag.diagnostic.totalFaults > 0) {
            sink.addLine(tr.format("gui.diagnostic.faults", diag.diagnostic.totalFaults));
            addedStats = true;
        }
        if (addedStats) {
            sink.addParagraphSpacing();
        }
        sink.addLine(timingLine(diag, tr));
    }

    static String resolveStatusText(
            boolean formed,
            MachineState state,
            ControllerDiagnosticModel diag,
            ControllerDiagnosticModel.Translator tr) {
        if (state == MachineState.REDSTONE_DISABLED) {
            return "§c" + tr.format("gui.controller.status.redstone_stopped");
        }
        if (state == MachineState.PARTIAL_UNLOADED) {
            return tr.format("gui.controller.status.chunk_unloaded");
        }
        if (!formed || state == MachineState.UNFORMED) {
            return tr.format("gui.controller.status.missing_structure");
        }
        if (diag == null) {
            return tr.format(ControllerDiagnosticModel.stateKey(state));
        }
        boolean anyActive = false;
        boolean anyOutputBlocked = state == MachineState.OUTPUT_BLOCKED;
        for (ControllerDiagnosticModel.SlotEntry slot : diag.slotEntries) {
            anyActive |= slot.active;
            anyOutputBlocked |= slot.state == ExecutionSlotPool.SlotState.OUTPUT_BLOCKED;
        }
        if (anyOutputBlocked) {
            return "§c" + tr.format("gui.diagnostic.state.output_blocked");
        }
        if (anyActive) {
            if (diag.reason != BlockingReason.NONE) {
                return "§c" + tr.format(ControllerDiagnosticModel.bottleneckKey(diag.reason));
            }
            return tr.format("gui.controller.status.crafting");
        }
        if (!diag.recipeFailure.isEmpty()) {
            return "§c" + diag.bottleneck(tr);
        }
        return tr.format("gui.controller.status.no_recipe");
    }

    private static String timingLine(ControllerDiagnosticModel diag, ControllerDiagnosticModel.Translator tr) {
        return tr.format(
                "gui.diagnostic.timing_short",
                String.format(Locale.ROOT, "%.1f", diag.avgMicros),
                String.format(Locale.ROOT, "%.1f", diag.p99Micros));
    }

    private static String progressLine(ControllerDiagnosticModel.SlotEntry slot) {
        int percent = slot.durationTicks <= 0 ? 0 : (int) Math.min(100, slot.elapsedTicks * 100.0 / slot.durationTicks);
        return I18n.format("gui.controller.status.crafting.progress", percent + "%");
    }

    private static final class CraftTweakerGuiHook {
        static List<String> collectExtraInfo(TileController tile) {
            try {
                if (!(tile.driver() instanceof com.shiver.mmceu.compat.crafttweaker.CraftTweakerDriver ctDriver)) {
                    return Collections.emptyList();
                }
                com.shiver.mmceu.compat.crafttweaker.controller.MachineController ctrl = ctDriver.controller();
                if (ctrl == null) {
                    return Collections.emptyList();
                }
                com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent event =
                        new com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent(ctrl);
                com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge.GLOBAL.post(
                        MachineEventType.GUI_RENDER, event);
                String[] info = event.getExtraInfo();
                return info == null || info.length == 0 ? Collections.emptyList() : Arrays.asList(info);
            } catch (LinkageError | RuntimeException ignored) {
                return Collections.emptyList();
            }
        }
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        selector.draw(guiLeft, guiTop, xSize, width, height, mouseX, mouseY);
        if (!selector.isOpen() && !selector.isMouseOverButtons(mouseX, mouseY)) {
            drawPanelTooltip(mouseX, mouseY);
        }
    }

    private void drawPanelTooltip(int mouseX, int mouseY) {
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
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        drawRecipeQueue();
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        statusPanel.begin(fontRenderer);
        populateStatusPanel(statusPanel);
        statusPanel.draw(mc, guiLeft, guiTop, mouseX - guiLeft, mouseY - guiTop);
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
        if (!drawCustomBackground()) {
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
