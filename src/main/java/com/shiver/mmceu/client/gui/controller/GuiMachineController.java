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
import java.util.Arrays;
import java.util.Collections;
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

public class GuiMachineController extends GuiContainerBase<ControllerContainer> {
    interface StatusSink {
        void addLine(String text);

        void addParagraphSpacing();
    }

    public static final ResourceLocation TEXTURES_CONTROLLER =
            new ResourceLocation("mmceu", "textures/gui/guicontroller_large.png");
    private static final int PANEL_X = 7, PANEL_Y = 7, PANEL_W = 136, PANEL_H = 116;

    protected final GuiScrollableTextPanel statusPanel;
    protected boolean controllerScrollHandled;
    protected final GuiControllerModeSelector selector;
    private boolean selectorPressed;

    public GuiMachineController(ControllerContainer container) {
        this(container, PANEL_X);
    }

    protected GuiMachineController(ControllerContainer container, int statusPanelX) {
        super(container);
        selector = new GuiControllerModeSelector(container, this::projectOrHighlight);
        statusPanel = new GuiScrollableTextPanel(statusPanelX, PANEL_Y, PANEL_W, PANEL_H);
        this.xSize = 176;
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

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        selectorPressed = selector.mouseClicked(x, y, button);
        if (!selectorPressed && !selector.isOpen() && statusPanel.mouseClicked(x - guiLeft, y - guiTop, button)) {
            return;
        }
        if (!selectorPressed) {
            super.mouseClicked(x, y, button);
        }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (!selectorPressed && !selector.isOpen()) {
            if (statusPanel.mouseDragged(y - guiTop, button)) {
                return;
            }
            super.mouseClickMove(x, y, button, elapsed);
        }
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        if (statusPanel.mouseReleased(button)) {
            return;
        }
        if (!selectorPressed && !selector.isOpen()) {
            super.mouseReleased(x, y, button);
        }
        selectorPressed = false;
    }

    @Override
    protected void keyTyped(char typed, int key) throws IOException {
        if (!selector.keyTyped(key)) {
            super.keyTyped(typed, key);
        }
    }

    protected ControllerDiagnosticModel activeDiagnostic() {
        return container.controller().structure() == null ? null : container.diagnostic;
    }

    protected void projectOrHighlight() {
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

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int rx = Mouse.getEventX() * this.width / this.mc.displayWidth - guiLeft;
        int ry = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1 - guiTop;
        int wheel = Mouse.getEventDWheel();
        controllerScrollHandled =
                selector.mouseScrolled(rx + guiLeft, ry + guiTop, wheel) || statusPanel.mouseScrolled(rx, ry, wheel);
    }

    protected boolean drawCustomBackground(boolean factoryController) {
        TileController tile = container.controller();
        MachineDefinition machine = tile.structure() != null ? tile.structure().definition : null;
        if (machine == null) {
            return false;
        }
        ResourceLocation background =
                factoryController ? machine.visual.factoryGuiBackground : machine.visual.controllerGuiBackground;
        if (background == null) {
            return false;
        }
        TextureManager textures = mc.getTextureManager();
        textures.bindTexture(background);
        if (textures.getTexture(background) == TextureUtil.MISSING_TEXTURE) {
            return false;
        }
        Gui.drawModalRectWithCustomSizedTexture(guiLeft, guiTop, 0, 0, this.xSize, this.ySize, this.xSize, this.ySize);
        return true;
    }

    protected boolean isFactoryPanel() {
        return false;
    }

    protected void populateStatusPanel(StatusSink sink) {
        TileController tile = container.controller();
        ControllerDiagnosticModel diag = activeDiagnostic();
        boolean formed = tile.structure() != null
                && tile.structure().definition != null
                && tile.structure().structureState() == StructureState.FORMED;
        String machineName = formed ? tile.structure().definition.meta.localizedName() : "";
        List<String> extraInfo = formed && Loader.isModLoaded("crafttweaker")
                ? CraftTweakerGuiHook.collectExtraInfo(tile)
                : Collections.emptyList();
        populatePanel(sink, formed, machineName, extraInfo, tile.state(), diag, I18n::format, isFactoryPanel());
    }

    static void populatePanel(
            StatusSink sink,
            boolean formed,
            String machineName,
            List<String> extraInfo,
            MachineState fallbackState,
            ControllerDiagnosticModel diag,
            ControllerDiagnosticModel.Translator tr,
            boolean factory) {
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
        if (factory) {
            populateFactoryStatus(sink, formed, state, diag, tr);
        } else {
            populateMachineStatus(sink, formed, state, diag, tr);
        }
    }

    private static void populateMachineStatus(
            StatusSink sink,
            boolean formed,
            MachineState state,
            ControllerDiagnosticModel diag,
            ControllerDiagnosticModel.Translator tr) {
        sink.addLine(tr.format("gui.controller.status"));
        sink.addLine(resolveStatusText(formed, state, diag, tr));
        sink.addParagraphSpacing();
        if (diag == null) {
            return;
        }
        for (ControllerDiagnosticModel.SlotEntry slot : diag.slotEntries) {
            if (!slot.active) {
                continue;
            }
            if (slot.durationTicks > 0) {
                sink.addLine(progressLine(slot, tr));
                sink.addParagraphSpacing();
            }
            if (slot.parallelism > 1) {
                sink.addLine(tr.format("gui.controller.parallelism", slot.parallelism));
                sink.addLine(tr.format("gui.controller.max_parallelism", diag.maxParallelism));
                sink.addParagraphSpacing();
            }
            break;
        }
        if (diag.diagnostic.totalFaults > 0) {
            sink.addLine(tr.format("gui.diagnostic.faults", diag.diagnostic.totalFaults));
            sink.addParagraphSpacing();
        }
        sink.addLine(timingLine(diag, tr));
    }

    private static void populateFactoryStatus(
            StatusSink sink,
            boolean formed,
            MachineState state,
            ControllerDiagnosticModel diag,
            ControllerDiagnosticModel.Translator tr) {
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
        }
        boolean hasIdleThread = ordinary > 0 ? running < ordinary : !anyActive;
        if (hasIdleThread) {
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

    protected static String progressLine(ControllerDiagnosticModel.SlotEntry slot) {
        return progressLine(slot, I18n::format);
    }

    private static String progressLine(
            ControllerDiagnosticModel.SlotEntry slot, ControllerDiagnosticModel.Translator tr) {
        int percent = slot.durationTicks <= 0 ? 0 : (int) Math.min(100, slot.elapsedTicks * 100.0 / slot.durationTicks);
        return tr.format("gui.controller.status.crafting.progress", percent + "%");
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

    protected void drawPanelTooltip(int mouseX, int mouseY) {
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        statusPanel.begin(fontRenderer);
        populateStatusPanel(statusPanel);
        statusPanel.draw(mc, guiLeft, guiTop, mouseX - guiLeft, mouseY - guiTop);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        if (drawCustomBackground(false)) {
            return;
        }
        this.mc.getTextureManager().bindTexture(TEXTURES_CONTROLLER);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
