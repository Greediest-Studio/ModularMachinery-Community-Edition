package com.shiver.mmceu.client.gui.controller;

import com.shiver.mmceu.api.event.MachineEventType;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.client.gui.container.ControllerContainer;
import com.shiver.mmceu.client.gui.container.ControllerDiagnosticModel;
import com.shiver.mmceu.client.gui.hatch.GuiContainerBase;
import com.shiver.mmceu.client.gui.hatch.PreviewMachineBridge;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.awt.Rectangle;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Loader;
import org.lwjgl.input.Mouse;

public class GuiMachineController extends GuiContainerBase<ControllerContainer> {
    public static final ResourceLocation TEXTURES_CONTROLLER =
            new ResourceLocation("mmceu", "textures/gui/guicontroller_large.png");
    private static final float FONT_SCALE = 0.72F;
    private static final int PANEL_X = 7, PANEL_Y = 7, PANEL_W = 136, PANEL_H = 116;

    protected int scrollOffset;
    protected int maxScroll;
    private boolean draggingStatus;
    private int dragOffset;

    private int thumbHeight() {
        int visible = (int) ((PANEL_H - 6) / (10 * FONT_SCALE));
        return Math.max(10, (PANEL_H - 4) * visible / (visible + maxScroll));
    }

    private void dragStatus(int y) {
        int travel = Math.max(1, PANEL_H - 4 - thumbHeight());
        int offset = Math.min(travel, Math.max(0, y - guiTop - PANEL_Y - 2 - dragOffset));
        scrollOffset = Math.round((float) offset * maxScroll / travel);
    }

    protected boolean controllerScrollHandled;
    protected final GuiControllerModeSelector selector;
    private boolean selectorPressed;

    public GuiMachineController(ControllerContainer container) {
        super(container);
        selector = new GuiControllerModeSelector(container, this::projectOrHighlight);
        this.xSize = 176;
        this.ySize = 213;
    }

    @Override
    public void initGui() {
        super.initGui();
        selector.close();
        selectorPressed = false;
    }

    public Rectangle popupBounds() {
        return selector.popupBounds();
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        selectorPressed = selector.mouseClicked(x, y, button);
        int x0 = guiLeft + statusPanelX() + PANEL_W - 4;
        int dy = y - guiTop - PANEL_Y - 2;
        if (button == 0
                && !selectorPressed
                && !selector.isOpen()
                && maxScroll > 0
                && x >= x0 - 2
                && x <= x0 + 3
                && dy >= 0
                && dy < PANEL_H - 4) {
            int h = thumbHeight();
            int top = (PANEL_H - 4 - h) * scrollOffset / maxScroll;
            dragOffset = dy >= top && dy < top + h ? dy - top : h / 2;
            draggingStatus = true;
            dragStatus(y);
            return;
        }
        if (!selectorPressed) {
            super.mouseClicked(x, y, button);
        }
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (draggingStatus) {
            dragStatus(y);
            return;
        }
        if (!selectorPressed && !selector.isOpen()) {
            super.mouseClickMove(x, y, button, elapsed);
        }
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        if (draggingStatus) {
            draggingStatus = false;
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
                        WorldPreviewManager.INSTANCE.projectOrSnapToController(def, pos, facing);
                    }
                }
                mc.player.closeScreen();
            });
            return;
        }
        TileController tile = container.controller();
        if (tile.structure() != null && tile.structure().definition != null) {
            WorldPreviewManager.INSTANCE.projectOrSnapToController(
                    tile.structure().definition, tile.getPos(), tile.facing());
            mc.player.closeScreen();
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        controllerScrollHandled = false;
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int rx = Mouse.getEventX() * this.width / this.mc.displayWidth - guiLeft;
            int ry = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1 - guiTop;
            if (selector.mouseScrolled(rx + guiLeft, ry + guiTop, wheel)) {
                controllerScrollHandled = true;
                return;
            }
            if (maxScroll > 0
                    && rx >= statusPanelX()
                    && rx < statusPanelX() + PANEL_W
                    && ry >= PANEL_Y
                    && ry < PANEL_Y + PANEL_H) {
                scrollOffset = Math.max(0, Math.min(maxScroll, scrollOffset + (wheel > 0 ? -1 : 1)));
                controllerScrollHandled = true;
            }
        }
    }

    protected boolean drawCustomBackground(boolean factoryController) {
        TileController tile = container.controller();
        MachineDefinition machine = tile.structure() != null ? tile.structure().definition : null;
        if (machine == null) {
            ItemStack bp = tile.getBlueprintStack();
            if (!bp.isEmpty()) {
                machine = ItemBlueprint.getAssociatedMachine(bp);
            }
        }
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

    protected int statusPanelX() {
        return PANEL_X;
    }

    protected List<String> buildStatusLines() {
        List<String> lines = new ArrayList<>();
        TileController tile = container.controller();
        ControllerDiagnosticModel diag = activeDiagnostic();

        MachineState state = diag == null ? tile.state() : diag.state;
        if (state == MachineState.REDSTONE_DISABLED) {
            return Collections.singletonList("§c" + localizeState(state));
        }
        ItemStack bpStack = tile.getBlueprintStack();
        MachineDefinition blueprint = bpStack.isEmpty() ? null : ItemBlueprint.getAssociatedMachine(bpStack);
        boolean formed = tile.structure() != null
                && tile.structure().definition != null
                && tile.structure().structureState() == StructureState.FORMED;
        if (blueprint != null || !formed) {
            lines.add(I18n.format(
                    "gui.controller.blueprint",
                    blueprint == null ? I18n.format("gui.controller.blueprint.none") : blueprint.meta.localizedName()));
        }
        lines.add(I18n.format(
                "gui.controller.structure",
                formed
                        ? tile.structure().definition.meta.localizedName()
                        : I18n.format("gui.controller.structure.none")));
        if (formed && Loader.isModLoaded("crafttweaker")) {
            lines.addAll(CraftTweakerGuiHook.collectExtraInfo(tile));
        }
        lines.add("");
        boolean explainIdle = diag != null
                && state == MachineState.SLEEP
                && (!diag.recipeFailure.isEmpty() || diag.reason != BlockingReason.NONE);
        lines.add(I18n.format("gui.controller.status") + " "
                + (explainIdle ? "§c" + diag.bottleneck(I18n::format) : localizeState(state)));
        if (diag != null) {
            addExecutionStatus(lines, diag);
            if (diag.diagnostic.totalFaults > 0) {
                lines.add(I18n.format("gui.diagnostic.faults", diag.diagnostic.totalFaults));
            }
            lines.add("");
            lines.add(I18n.format(
                    "gui.diagnostic.timing_short",
                    String.format(Locale.ROOT, "%.1f", diag.avgMicros),
                    String.format(Locale.ROOT, "%.1f", diag.p99Micros)));
        }
        return lines;
    }

    protected void addExecutionStatus(List<String> lines, ControllerDiagnosticModel diag) {
        for (ControllerDiagnosticModel.SlotEntry slot : diag.slotEntries) {
            if (!slot.active) {
                continue;
            }
            lines.add(progressLine(slot));
            addParallelism(lines, slot.parallelism, diag.maxParallelism);
            break;
        }
    }

    protected static String progressLine(ControllerDiagnosticModel.SlotEntry slot) {
        int percent = slot.durationTicks <= 0 ? 0 : (int) Math.min(100, slot.elapsedTicks * 100.0 / slot.durationTicks);
        return I18n.format("gui.controller.status.crafting.progress", percent + "%");
    }

    protected static void addParallelism(List<String> lines, long active, int maximum) {
        if (active > 1) {
            lines.add(I18n.format("gui.controller.parallelism", active));
            lines.add(I18n.format("gui.controller.max_parallelism", maximum));
        }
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

    protected static String localizeState(MachineState state) {
        return I18n.format(ControllerDiagnosticModel.stateKey(state));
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
        List<String> raw = buildStatusLines();
        List<String> wrapped = new ArrayList<>();
        int maxTextWidth = (int) ((PANEL_W - 8) / FONT_SCALE);
        for (String line : raw) {
            if (line.isEmpty()) {
                wrapped.add("");
            } else {
                wrapped.addAll(fontRenderer.listFormattedStringToWidth(line, maxTextWidth));
            }
        }

        int lineStep = 10;
        int visibleLines = (int) ((PANEL_H - 6) / (lineStep * FONT_SCALE));
        maxScroll = Math.max(0, wrapped.size() - visibleLines);
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll));

        GlStateManager.pushMatrix();
        GlStateManager.scale(FONT_SCALE, FONT_SCALE, 1.0F);
        float baseX = (statusPanelX() + 4) / FONT_SCALE;
        float baseY = (PANEL_Y + 4) / FONT_SCALE;
        for (int i = 0; i < visibleLines && (scrollOffset + i) < wrapped.size(); i++) {
            fontRenderer.drawStringWithShadow(wrapped.get(scrollOffset + i), baseX, baseY + i * lineStep, 0xFFFFFF);
        }
        GlStateManager.popMatrix();

        if (maxScroll > 0) {
            int barX = statusPanelX() + PANEL_W - 4;
            int barTop = PANEL_Y + 2;
            int barH = PANEL_H - 4;
            Gui.drawRect(barX, barTop, barX + 2, barTop + barH, 0x55000000);
            int thumbH = thumbHeight();
            int thumbY = barTop + (barH - thumbH) * scrollOffset / maxScroll;
            Gui.drawRect(barX, thumbY, barX + 2, thumbY + thumbH, 0xCCFFFFFF);
        }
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
