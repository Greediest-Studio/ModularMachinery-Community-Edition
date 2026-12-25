package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.event.MachineEventType;
import com.shiver.mmceu.api.machine.MachineState;
import com.shiver.mmceu.api.structure.StructureState;
import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import com.shiver.mmceu.core.item.ItemBlueprint;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktControllerAction;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.machine.component.ExecutionSlotPool;
import com.shiver.mmceu.structure.MachineDefinition;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Loader;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Restored original MMCE Machine Controller GUI using textures/gui/guicontroller_large.png. */
public class GuiMachineController extends GuiContainerBase<ControllerContainer> {
    public static final ResourceLocation TEXTURES_CONTROLLER = new ResourceLocation("mmceu", "textures/gui/guicontroller_large.png");
    private static final float FONT_SCALE = 0.72F;
    private static final int PANEL_X = 7, PANEL_Y = 7, PANEL_W = 136, PANEL_H = 116;

    protected int scrollOffset;
    protected int maxScroll;
    protected boolean controllerScrollHandled;
    private int modeGroup;
    protected GuiButton btnRefresh, btnModel, btnMode, btnHighlight;

    public GuiMachineController(ControllerContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 213;
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        // Original MMCE right-column 18x18 buttons positioned directly below the Blueprint slot (xSize - 26).
        int colX = guiLeft + xSize - 26;
        btnHighlight = addButton(new GuiButton(3, colX, guiTop + 46, 18, 18, "P"));
        btnModel = addButton(new GuiButton(1, colX, guiTop + 66, 18, 18, "G"));
        btnMode = addButton(new GuiButton(2, colX, guiTop + 86, 18, 18, "M"));
        btnRefresh = addButton(new GuiButton(0, colX, guiTop + 106, 18, 18, "R"));
    }

    protected String modelLabel() {
        TileController tile = container.controller();
        return I18n.format("gui.controller.settings.geo_model",
                I18n.format(tile.modelEnabled() ? "gui.controller.settings.enabled" : "gui.controller.settings.disabled"));
    }

    protected String modeLabel() {
        TileController tile = container.controller();
        if (tile.structure() == null || tile.structure().definition == null) return "-";
        return tile.structure().definition.meta.modes.isEmpty() ? "-" : tile.modes().current(modeGroup).id;
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        TileController tile = container.controller();
        if (button.id == 0) {
            MMCEUNetwork.CHANNEL.sendToServer(new PktControllerAction(tile.getPos(), PktControllerAction.REFRESH));
        } else if (button.id == 1) {
            MMCEUNetwork.CHANNEL.sendToServer(new PktControllerAction(tile.getPos(), PktControllerAction.TOGGLE_MODEL));
        } else if (button.id == 2) {
            if (tile.structure() != null && tile.structure().definition != null) {
                if (isShiftKeyDown()) modeGroup = (modeGroup + 1) % tile.modes().groupCount();
                else MMCEUNetwork.CHANNEL.sendToServer(new PktControllerAction(tile.getPos(), tile.modes().next(modeGroup)));
            }
        } else if (button.id == 3) {
            projectOrHighlight();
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
                    if (def != null) WorldPreviewManager.INSTANCE.projectOrSnapToController(def, pos, facing);
                }
                mc.player.closeScreen();
            });
            return;
        }
        TileController tile = container.controller();
        if (tile.structure() != null && tile.structure().definition != null) {
            WorldPreviewManager.INSTANCE.projectOrSnapToController(tile.structure().definition, tile.getPos(), tile.facing());
            mc.player.closeScreen();
        }
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        controllerScrollHandled = false;
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && maxScroll > 0) {
            int rx = Mouse.getEventX() * this.width / this.mc.displayWidth - guiLeft;
            int ry = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1 - guiTop;
            if (rx >= statusPanelX() && rx < statusPanelX() + PANEL_W && ry >= PANEL_Y && ry < PANEL_Y + PANEL_H) {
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
            if (!bp.isEmpty()) machine = ItemBlueprint.getAssociatedMachine(bp);
        }
        if (machine == null) return false;
        ResourceLocation background = factoryController
                ? machine.visual.factoryGuiBackground : machine.visual.controllerGuiBackground;
        if (background == null) return false;
        TextureManager textures = mc.getTextureManager();
        textures.bindTexture(background);
        if (textures.getTexture(background) == TextureUtil.MISSING_TEXTURE) {
            return false;
        }
        Gui.drawModalRectWithCustomSizedTexture(guiLeft, guiTop, 0, 0, this.xSize, this.ySize, this.xSize, this.ySize);
        return true;
    }

    protected int statusPanelX() { return PANEL_X; }

    protected List<String> buildStatusLines() {
        List<String> lines = new ArrayList<>();
        TileController tile = container.controller();
        ControllerDiagnosticModel diag = activeDiagnostic();

        ItemStack bpStack = tile.getBlueprintStack();
        MachineDefinition bpMachine = bpStack.isEmpty() ? null : ItemBlueprint.getAssociatedMachine(bpStack);
        if (bpMachine != null) {
            lines.add(I18n.format("gui.controller.blueprint", ""));
            lines.add(" " + bpMachine.meta.localizedName());
            lines.add("");
        } else if (tile.structure() == null || tile.structure().structureState() != StructureState.FORMED) {
            lines.add(I18n.format("gui.controller.blueprint", I18n.format("gui.controller.blueprint.none")));
            lines.add("");
        }

        if (tile.structure() != null && tile.structure().definition != null && tile.structure().structureState() == StructureState.FORMED) {
            lines.add(I18n.format("gui.controller.structure", ""));
            lines.add(" " + tile.structure().definition.meta.localizedName());
            if (Loader.isModLoaded("crafttweaker")) {
                List<String> extra = CraftTweakerGuiHook.collectExtraInfo(tile);
                if (!extra.isEmpty()) {
                    lines.add("");
                    lines.addAll(extra);
                }
            }
            lines.add("");
        } else {
            lines.add(I18n.format("gui.controller.structure", I18n.format("gui.controller.structure.none")));
            lines.add("");
        }

        lines.add(I18n.format("gui.controller.status"));
        MachineState state = diag != null ? diag.state : (tile.structure() == null ? MachineState.UNFORMED : tile.state());
        lines.add(" " + localizeState(state));

        if (diag != null) {
            if (!diag.recipeFailure.isEmpty() || diag.reason != com.shiver.mmceu.machine.component.DiagnosticMetrics.BlockingReason.NONE) {
                lines.add("§c" + diag.bottleneck(I18n::format));
            }
            if (!diag.slotEntries.isEmpty()) {
                lines.add("");
                for (ControllerDiagnosticModel.SlotEntry s : diag.slotEntries) {
                    lines.add(diag.formatSlot(s, I18n::format));
                }
            }
            if (diag.diagnostic.totalFaults > 0) {
                lines.add("");
                lines.add(I18n.format("gui.diagnostic.faults", diag.diagnostic.totalFaults));
            }
            lines.add("");
            lines.add(I18n.format("gui.diagnostic.timing_short",
                    String.format(Locale.ROOT, "%.1f", diag.avgMicros),
                    String.format(Locale.ROOT, "%.1f", diag.p99Micros)));
        } else if (tile.structure() != null) {
            for (ExecutionSlotPool.Slot slot : tile.slots()) {
                if (slot.active() && slot.durationTicks() > 0) {
                    int pct = (int) ((slot.elapsedTicks() * 100L) / slot.durationTicks());
                    lines.add(I18n.format("gui.controller.status.crafting.progress", pct + "%"));
                    if (slot.parallelism() > 1) {
                        lines.add(I18n.format("gui.controller.parallelism", slot.parallelism()));
                    }
                }
            }
        }
        return lines;
    }

    private static final class CraftTweakerGuiHook {
        static List<String> collectExtraInfo(TileController tile) {
            try {
                if (!(tile.driver() instanceof com.shiver.mmceu.compat.crafttweaker.CraftTweakerDriver ctDriver)) {
                    return Collections.emptyList();
                }
                com.shiver.mmceu.compat.crafttweaker.controller.MachineController ctrl = ctDriver.controller();
                if (ctrl == null) return Collections.emptyList();
                com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent event =
                        new com.shiver.mmceu.compat.crafttweaker.event.ControllerGUIRenderEvent(ctrl);
                com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge.GLOBAL.post(MachineEventType.GUI_RENDER, event);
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
        if (btnRefresh != null && btnRefresh.isMouseOver()) {
            drawHoveringText(Collections.singletonList(I18n.format("gui.controller.settings.refresh")), mouseX, mouseY);
            return;
        }
        if (btnModel != null && btnModel.isMouseOver()) {
            drawHoveringText(Collections.singletonList(modelLabel()), mouseX, mouseY);
            return;
        }
        if (btnMode != null && btnMode.isMouseOver()) {
            TileController machine = container.controller();
            List<String> help = new java.util.ArrayList<>();
            help.add(I18n.format("gui.controller.mode.current", modeLabel()));
            if (machine.structure() != null && machine.modes().groupCount() > 1) {
                help.add(I18n.format("gui.controller.mode.group"));
                for (int i = 0; i < machine.modes().groupCount(); i++) help.add(machine.modes().current(i).id);
            }
            drawHoveringText(help, mouseX, mouseY);
            return;
        }
        if (btnHighlight != null && btnHighlight.isMouseOver()) {
            drawHoveringText(Collections.singletonList(I18n.format("gui.preview.button.project")), mouseX, mouseY);
            return;
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        TileController tile = container.controller();
        boolean bound = tile.structure() != null && tile.structure().definition != null;
        btnRefresh.enabled = bound || !tile.isDedicatedController() && tile.getBlueprintStack().isEmpty();
        btnModel.enabled = bound;
        btnMode.enabled = bound && tile.structure().definition.meta.modes.size() > 1;
        btnHighlight.enabled = bound;

        List<String> raw = buildStatusLines();
        List<String> wrapped = new ArrayList<>();
        int maxTextWidth = (int) ((PANEL_W - 8) / FONT_SCALE);
        for (String line : raw) {
            if (line.isEmpty()) wrapped.add("");
            else wrapped.addAll(fontRenderer.listFormattedStringToWidth(line, maxTextWidth));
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
            int thumbH = Math.max(10, barH * visibleLines / wrapped.size());
            int thumbY = barTop + (barH - thumbH) * scrollOffset / maxScroll;
            Gui.drawRect(barX, thumbY, barX + 2, thumbY + thumbH, 0xCCFFFFFF);
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        if (drawCustomBackground(false)) return;
        this.mc.getTextureManager().bindTexture(TEXTURES_CONTROLLER);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
