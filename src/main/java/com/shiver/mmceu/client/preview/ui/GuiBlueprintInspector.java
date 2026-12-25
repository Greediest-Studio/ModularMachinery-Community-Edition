package com.shiver.mmceu.client.preview.ui;

import com.shiver.mmceu.client.preview.data.PreviewMaterials;
import com.shiver.mmceu.client.preview.data.PreviewUpgrade;
import com.shiver.mmceu.client.preview.state.PreviewSceneCache;
import com.shiver.mmceu.client.preview.state.PreviewSceneController;
import com.shiver.mmceu.client.preview.state.PreviewViewMode;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

public class GuiBlueprintInspector extends GuiScreen {
    private static final int HEADER_H = 22;
    private static final int PAD = 6;
    private static final int SLOT_SZ = 18;

    protected final MachineDefinition machine;

    @Nullable
    protected final GuiScreen parentScreen;

    protected final PreviewSceneController controller;
    protected final PreviewViewportWidget viewport;

    private int winX, winY, winW, winH;
    private int vpX, vpY, vpW, vpH;
    private int sideX, sideW;
    private int ctrlPanelY, ctrlPanelH;
    private int selPanelY, selPanelH;
    private int matPanelY, matPanelH;
    private int modeBtnY, modeBtnW;
    private int sliderX, sliderY, sliderW;
    private int stepMinusX, stepPlusX, stepY;
    private int miniBarY;
    private int projectBtnY, projectBtnH = 18;
    private int gridX, gridY, gridCols, gridRows;
    private int scrollX, scrollY, scrollW = 7, scrollH;
    private int matTabBtnX, matTabBtnW, upgTabBtnX, upgTabBtnW, listTabY;
    private boolean showUpgradesList = false;
    private int listScrollRow = 0;
    private int variantPage = 0;
    private int varPrevBtnX = 0;
    private int varNextBtnX = 0;

    @Nullable
    private BlockPos lastSelectedPos = null;

    private boolean draggingHSlider = false;
    private boolean draggingScrollbar = false;

    private ItemStack hoveredJeiStack = ItemStack.EMPTY;
    private List<String> pendingTooltip = Collections.emptyList();

    public GuiBlueprintInspector(@Nonnull MachineDefinition machine) {
        this(machine, null);
    }

    public GuiBlueprintInspector(@Nonnull MachineDefinition machine, @Nullable GuiScreen parentScreen) {
        this.machine = machine;
        this.parentScreen = parentScreen;
        this.controller = PreviewSceneCache.getOrCreate(machine);
        this.viewport = new PreviewViewportWidget(controller, true);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        computeResponsiveLayout();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        viewport.cancelDrag();
        draggingHSlider = false;
        draggingScrollbar = false;
        super.onGuiClosed();
    }

    private void computeResponsiveLayout() {
        winW = Math.min(width - 16, Math.max(Math.min(420, width - 8), Math.round(width * 0.90f)));
        winH = Math.min(height - 14, Math.max(Math.min(260, height - 8), Math.round(height * 0.88f)));
        winX = (width - winW) / 2;
        winY = (height - winH) / 2;

        sideW = Math.max(148, Math.min(216, Math.round(winW * 0.30f)));
        sideX = winX + winW - sideW - PAD;

        vpX = winX + PAD;
        vpY = winY + HEADER_H + PAD;
        vpW = Math.max(120, sideX - vpX - PAD);
        vpH = Math.max(120, winH - HEADER_H - PAD * 2);
        viewport.setBounds(vpX, vpY, vpW, vpH);

        ctrlPanelY = vpY;
        ctrlPanelH = 104;
        modeBtnY = ctrlPanelY + 15;
        modeBtnW = (sideW - 12 - 6) / 3;
        stepY = modeBtnY + 18;
        stepPlusX = sideX + sideW - 18;
        stepMinusX = stepPlusX - 15;
        sliderX = sideX + 6;
        sliderY = stepY + 14;
        sliderW = sideW - 12;
        miniBarY = sliderY + 13;
        projectBtnY = miniBarY + 20;

        selPanelY = ctrlPanelY + ctrlPanelH + 5;
        selPanelH = 68;

        matPanelY = selPanelY + selPanelH + 5;
        matPanelH = Math.max(58, (winY + winH - PAD) - matPanelY);

        listTabY = matPanelY + 4;
        matTabBtnX = sideX + 5;
        matTabBtnW = 54;
        upgTabBtnX = matTabBtnX + matTabBtnW + 3;
        upgTabBtnW = 54;

        gridX = sideX + 6;
        gridY = matPanelY + 18;
        int availW = sideW - 12 - scrollW - 3;
        int availH = matPanelH - 23;
        gridCols = Math.max(1, availW / SLOT_SZ);
        gridRows = Math.max(1, availH / SLOT_SZ);

        scrollX = gridX + gridCols * SLOT_SZ + 3;
        scrollY = gridY;
        scrollH = Math.max(18, gridRows * SLOT_SZ);
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        controller.tickRenderFrame();
        handleActiveDrags(mouseX, mouseY);

        hoveredJeiStack = ItemStack.EMPTY;
        pendingTooltip = Collections.emptyList();

        PreviewGuiTextures.drawMcPanel(winX, winY, winW, winH);

        renderHeaderBar(mouseX, mouseY);

        viewport.render(vpX, vpY, vpX, vpY, fontRenderer);

        renderControlsSubPanel(mouseX, mouseY);
        renderSelectedBlockSubPanel(mouseX, mouseY);
        renderMaterialsSubPanel(mouseX, mouseY);

        super.drawScreen(mouseX, mouseY, partialTicks);

        if (!pendingTooltip.isEmpty()) {
            drawHoveringText(pendingTooltip, mouseX, mouseY);
        }
    }

    private void renderHeaderBar(int mx, int my) {
        int hx = winX + 2;
        int hy = winY + 2;
        int hw = winW - 4;
        PreviewGuiTextures.drawBeveledBox(
                hx,
                hy,
                hw,
                HEADER_H - 2,
                PreviewGuiTextures.HEADER_BG,
                PreviewGuiTextures.HEADER_HI,
                PreviewGuiTextures.HEADER_SH,
                PreviewGuiTextures.PANEL_OUTER);

        PreviewGuiTextures.drawItemInSlot(mc, controller.getControllerIconStack(), hx + 4, hy + 2, 16, 1);

        int closeX = hx + hw - 18;
        int closeY = hy + 3;
        boolean closeHover = inRect(mx, my, closeX, closeY, 14, 14);
        PreviewGuiTextures.drawMcButton(closeX, closeY, 14, 14, closeHover, false, false, false);
        PreviewGuiTextures.drawIcon(
                PreviewGuiTextures.ICON_CLOSE_X, PreviewGuiTextures.ICON_CLOSE_Y, closeX + 2, closeY + 2, 10);
        if (closeHover) {
            pendingTooltip = Collections.singletonList(I18n.format("gui.preview.button.close.tip"));
        }

        String title = I18n.format("gui.preview.inspector.title") + " - " + machine.meta.localizedName() + " ("
                + controller.getDimensionBadgeText() + ")";
        int maxTitleW = Math.max(40, closeX - (hx + 24) - 6);
        String trimmed = PreviewGuiTextures.trimWithEllipsis(fontRenderer, title, maxTitleW);
        int tw = fontRenderer.getStringWidth(trimmed);
        int tx = hx + 24 + Math.max(0, (maxTitleW - tw) / 2);
        fontRenderer.drawStringWithShadow(trimmed, tx, hy + 6, PreviewGuiTextures.TEXT_WHITE);

        if (inRect(mx, my, hx + 22, hy + 2, maxTitleW, 16)) {
            List<String> tips = new ArrayList<>();
            tips.add(TextFormatting.GOLD + machine.meta.localizedName());
            tips.addAll(controller.getMachineExtraInfoTooltip());
            pendingTooltip = tips;
        }
    }

    private void renderControlsSubPanel(int mx, int my) {
        PreviewGuiTextures.drawMcSubPanel(sideX, ctrlPanelY, sideW, ctrlPanelH);

        fontRenderer.drawStringWithShadow(
                I18n.format("gui.preview.section.controls"), sideX + 6, ctrlPanelY + 4, PreviewGuiTextures.TEXT_GOLD);

        PreviewViewMode mode = controller.getViewMode();
        PreviewViewMode[] modes = {PreviewViewMode.FULL_3D, PreviewViewMode.SINGLE_SLICE, PreviewViewMode.BUILD_UP};
        String[] modeLabels = {
            I18n.format("gui.preview.mode.short.3d"),
            I18n.format("gui.preview.mode.short.slice"),
            I18n.format("gui.preview.mode.short.buildup")
        };
        for (int i = 0; i < 3; i++) {
            int bx = sideX + 6 + i * (modeBtnW + 3);
            boolean active = mode == modes[i];
            boolean hover = inRect(mx, my, bx, modeBtnY, modeBtnW, 15);
            PreviewGuiTextures.drawMcButton(bx, modeBtnY, modeBtnW, 15, hover, active, false, false);
            float scale = 0.80f;
            int lw = Math.round(fontRenderer.getStringWidth(modeLabels[i]) * scale);
            PreviewGuiTextures.drawScaledString(
                    fontRenderer,
                    modeLabels[i],
                    bx + (modeBtnW - lw) / 2.0f,
                    modeBtnY + 4.0f,
                    scale,
                    active ? PreviewGuiTextures.TEXT_WHITE : 0xFF222222,
                    active);
        }

        int curDisplay = mode == PreviewViewMode.FULL_3D
                ? controller.getTotalLayers()
                : controller.getCurrentLayerDisplayIndex();
        String layerText = "Y: " + curDisplay + " / " + controller.getTotalLayers();
        fontRenderer.drawStringWithShadow(layerText, sideX + 6, stepY + 2, PreviewGuiTextures.TEXT_WHITE);

        boolean minusH = inRect(mx, my, stepMinusX, stepY, 13, 12);
        PreviewGuiTextures.drawMcButton(stepMinusX, stepY, 13, 12, minusH, false, false, false);
        PreviewGuiTextures.drawIcon(
                PreviewGuiTextures.ICON_MINUS_X, PreviewGuiTextures.ICON_MINUS_Y, stepMinusX + 2, stepY + 2, 9);

        boolean plusH = inRect(mx, my, stepPlusX, stepY, 13, 12);
        PreviewGuiTextures.drawMcButton(stepPlusX, stepY, 13, 12, plusH, false, false, false);
        PreviewGuiTextures.drawIcon(
                PreviewGuiTextures.ICON_PLUS_X, PreviewGuiTextures.ICON_PLUS_Y, stepPlusX + 2, stepY + 2, 9);

        PreviewGuiTextures.drawRecessedBox(sliderX, sliderY + 2, sliderW, 5, 0xFF555555);
        int minY = controller.getMinPatternY();
        int maxY = controller.getMaxPatternY();
        int span = Math.max(1, maxY - minY);
        float frac = mode == PreviewViewMode.FULL_3D
                ? 1.0f
                : (float) (controller.getCurrentLayerPatternY() - minY) / (float) span;
        frac = Math.max(0.0f, Math.min(1.0f, frac));

        int knobW = 8;
        int knobX = sliderX + Math.round(frac * (sliderW - knobW));
        if (mode == PreviewViewMode.BUILD_UP && knobX > sliderX + 1) {
            Gui.drawRect(sliderX + 1, sliderY + 3, knobX + knobW / 2, sliderY + 6, PreviewGuiTextures.PROGRESS_CYAN);
        }
        boolean sliderHover = draggingHSlider || inRect(mx, my, sliderX, sliderY, sliderW, 10);
        PreviewGuiTextures.drawMcButton(knobX, sliderY, knobW, 9, sliderHover, draggingHSlider, false, false);

        int bx = sideX + 6;
        int bs = 16;
        renderMiniIconBtn(
                bx,
                miniBarY,
                bs,
                mx,
                my,
                false,
                PreviewGuiTextures.ICON_RESET_X,
                PreviewGuiTextures.ICON_RESET_Y,
                Collections.singletonList(I18n.format("gui.preview.button.reset_center.tip")));
        bx += bs + 3;
        boolean ctrlOn = controller.isHighlightController();
        renderMiniIconBtn(
                bx,
                miniBarY,
                bs,
                mx,
                my,
                ctrlOn,
                ctrlOn ? PreviewGuiTextures.ICON_TARGET_ON_X : PreviewGuiTextures.ICON_TARGET_OFF_X,
                ctrlOn ? PreviewGuiTextures.ICON_TARGET_ON_Y : PreviewGuiTextures.ICON_TARGET_OFF_Y,
                Collections.singletonList(I18n.format(
                        ctrlOn
                                ? "gui.preview.button.toggle_controller_highlight.disable.tip"
                                : "gui.preview.button.toggle_controller_highlight.enable.tip")));
        bx += bs + 3;
        boolean formed = controller.isStructureFormed();
        renderMiniIconBtn(
                bx,
                miniBarY,
                bs,
                mx,
                my,
                formed,
                formed ? PreviewGuiTextures.ICON_FORMED_ON_X : PreviewGuiTextures.ICON_FORMED_OFF_X,
                formed ? PreviewGuiTextures.ICON_FORMED_ON_Y : PreviewGuiTextures.ICON_FORMED_OFF_Y,
                Collections.singletonList(I18n.format(
                        formed ? "gui.preview.button.toggle_unformed.tip" : "gui.preview.button.toggle_formed.tip")));
        bx += bs + 3;
        boolean cycle = controller.isCycleBlocks();
        renderMiniIconBtn(
                bx,
                miniBarY,
                bs,
                mx,
                my,
                cycle,
                cycle ? PreviewGuiTextures.ICON_CYCLE_ON_X : PreviewGuiTextures.ICON_CYCLE_OFF_X,
                cycle ? PreviewGuiTextures.ICON_CYCLE_ON_Y : PreviewGuiTextures.ICON_CYCLE_OFF_Y,
                cycle
                        ? Collections.singletonList(
                                I18n.format("gui.preview.button.disable_cycle_replaceable_blocks.tip"))
                        : Arrays.asList(
                                I18n.format("gui.preview.button.enable_cycle_replaceable_blocks.tip.0"),
                                I18n.format("gui.preview.button.enable_cycle_replaceable_blocks.tip.1")));

        if (controller.hasDynamicPatterns()) {
            bx += bs + 6;
            renderMiniIconBtn(
                    bx,
                    miniBarY,
                    bs,
                    mx,
                    my,
                    false,
                    PreviewGuiTextures.ICON_MINUS_X,
                    PreviewGuiTextures.ICON_MINUS_Y,
                    Collections.singletonList(I18n.format(
                            "gui.preview.button.dynamic_pattern_subtract.tip", controller.getDynamicPatternSize())));
            bx += bs + 2;
            renderMiniIconBtn(
                    bx,
                    miniBarY,
                    bs,
                    mx,
                    my,
                    false,
                    PreviewGuiTextures.ICON_PLUS_X,
                    PreviewGuiTextures.ICON_PLUS_Y,
                    Collections.singletonList(I18n.format(
                            "gui.preview.button.dynamic_pattern_plus.tip", controller.getDynamicPatternSize())));
        }

        boolean projH = inRect(mx, my, sideX + 6, projectBtnY, sideW - 12, projectBtnH);
        PreviewGuiTextures.drawMcButton(sideX + 6, projectBtnY, sideW - 12, projectBtnH, projH, false, true, false);
        String projLabel = I18n.format("gui.preview.button.project_world");
        int pw = fontRenderer.getStringWidth(projLabel);
        fontRenderer.drawStringWithShadow(
                projLabel, sideX + 6 + (sideW - 12 - pw) / 2.0f, projectBtnY + 5, PreviewGuiTextures.TEXT_WHITE);
        if (projH) {
            pendingTooltip = Collections.singletonList(I18n.format("gui.preview.button.place_world_preview.tip"));
        }
    }

    private void renderMiniIconBtn(
            int x, int y, int size, int mx, int my, boolean active, int iconX, int iconY, List<String> tooltip) {
        boolean hover = inRect(mx, my, x, y, size, size);
        PreviewGuiTextures.drawMcButton(x, y, size, size, hover, active, false, false);
        PreviewGuiTextures.drawIcon(iconX, iconY, x + 2, y + 2, size - 4);
        if (hover) {
            pendingTooltip = tooltip;
        }
    }

    private void renderSelectedBlockSubPanel(int mx, int my) {
        PreviewGuiTextures.drawMcSubPanel(sideX, selPanelY, sideW, selPanelH);
        fontRenderer.drawStringWithShadow(
                I18n.format("gui.preview.section.selected"), sideX + 6, selPanelY + 4, PreviewGuiTextures.TEXT_GOLD);

        PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
        if (sel == null) {
            String msg = I18n.format("gui.preview.inspect.empty");
            PreviewGuiTextures.drawScaledString(
                    fontRenderer,
                    PreviewGuiTextures.trimWithEllipsis(fontRenderer, msg, Math.round((sideW - 12) / 0.8f)),
                    sideX + 6,
                    selPanelY + 28,
                    0.8f,
                    0xFFE0E0E0,
                    true);
            return;
        }

        BlockPos curSelPos = sel.getWorldPos();
        if (!curSelPos.equals(lastSelectedPos)) {
            lastSelectedPos = curSelPos;
            variantPage = 0;
        }

        int slotX = sideX + 6;
        int slotY = selPanelY + 16;
        boolean mainHover = inRect(mx, my, slotX, slotY, 20, 20);
        PreviewGuiTextures.drawSlot(slotX, slotY, 20, mainHover, PreviewGuiTextures.SLOT_HIGHLIGHT_GREEN);
        PreviewGuiTextures.drawItemInSlot(mc, sel.getMainStack(), slotX, slotY, 20, 1);
        if (mainHover) {
            hoveredJeiStack = sel.getMainStack();
            pendingTooltip = getItemTooltip(sel.getMainStack());
        }

        int textX = slotX + 24;
        int maxTW = Math.max(20, sideX + sideW - textX - 5);
        String name =
                PreviewGuiTextures.trimWithEllipsis(fontRenderer, sel.getDisplayName(), Math.round(maxTW / 0.82f));
        PreviewGuiTextures.drawScaledString(
                fontRenderer, name, textX, slotY + 2, 0.82f, PreviewGuiTextures.TEXT_WHITE, true);

        BlockPos rel = sel.getRelativePos();
        String coords = String.format("(%+d, %+d, %+d)", rel.getX(), rel.getY(), rel.getZ());
        PreviewGuiTextures.drawScaledString(
                fontRenderer, coords, textX, slotY + 12, 0.78f, PreviewGuiTextures.TEXT_CYAN, true);

        List<ItemStack> variants = sel.getReplaceableVariants();
        int pageSize = Math.max(1, (sideW - 12) / SLOT_SZ);
        int totalPages = Math.max(1, (variants.size() + pageSize - 1) / pageSize);
        variantPage = Math.max(0, Math.min(variantPage, totalPages - 1));
        int startIdx = variantPage * pageSize;
        int endIdx = Math.min(variants.size(), startIdx + pageSize);

        int labelMaxW = sideW - 12;
        if (totalPages > 1) {
            int btnW = 10, btnH = 10, btnY = selPanelY + 36;
            String rangeStr = (startIdx + 1) + "-" + endIdx + "/" + variants.size();
            float rScale = 0.70f;
            int rw = Math.round(fontRenderer.getStringWidth(rangeStr) * rScale);

            varNextBtnX = sideX + sideW - 6 - btnW;
            int rangeX = varNextBtnX - rw - 2;
            varPrevBtnX = rangeX - btnW - 2;
            labelMaxW = Math.max(24, varPrevBtnX - (sideX + 6) - 4);

            boolean prevDis = variantPage <= 0;
            boolean nextDis = variantPage >= totalPages - 1;
            boolean prevH = !prevDis && inRect(mx, my, varPrevBtnX, btnY, btnW, btnH);
            boolean nextH = !nextDis && inRect(mx, my, varNextBtnX, btnY, btnW, btnH);

            PreviewGuiTextures.drawMcButton(varPrevBtnX, btnY, btnW, btnH, prevH, false, false, prevDis);
            PreviewGuiTextures.drawScaledString(
                    fontRenderer,
                    "<",
                    varPrevBtnX + 3.0f,
                    btnY + 2.0f,
                    0.72f,
                    prevDis ? 0xFF707070 : 0xFF202020,
                    false);

            PreviewGuiTextures.drawScaledString(
                    fontRenderer, rangeStr, rangeX, btnY + 2.5f, rScale, PreviewGuiTextures.TEXT_CYAN, true);

            PreviewGuiTextures.drawMcButton(varNextBtnX, btnY, btnW, btnH, nextH, false, false, nextDis);
            PreviewGuiTextures.drawScaledString(
                    fontRenderer,
                    ">",
                    varNextBtnX + 3.0f,
                    btnY + 2.0f,
                    0.72f,
                    nextDis ? 0xFF707070 : 0xFF202020,
                    false);
        }

        String varLabel = PreviewGuiTextures.trimWithEllipsis(
                fontRenderer, I18n.format("gui.preview.inspect.variants_label"), Math.round(labelMaxW / 0.75f));
        PreviewGuiTextures.drawScaledString(fontRenderer, varLabel, sideX + 6, selPanelY + 38, 0.75f, 0xFFE6E6E6, true);

        int vy = selPanelY + 47;
        for (int i = 0; i < pageSize; i++) {
            int vIdx = startIdx + i;
            if (vIdx >= variants.size()) {
                break;
            }
            int vx = sideX + 6 + i * SLOT_SZ;
            boolean vh = inRect(mx, my, vx, vy, SLOT_SZ, SLOT_SZ);
            PreviewGuiTextures.drawSlot(vx, vy, SLOT_SZ, vh, 0);
            PreviewGuiTextures.drawItemInSlot(mc, variants.get(vIdx), vx, vy, SLOT_SZ, 1);
            if (vh) {
                hoveredJeiStack = variants.get(vIdx);
                List<String> tips = getItemTooltip(variants.get(vIdx));
                tips.add(TextFormatting.GRAY + I18n.format("gui.preview.inspect.variant.tip"));
                pendingTooltip = tips;
            }
        }
    }

    private void renderMaterialsSubPanel(int mx, int my) {
        PreviewGuiTextures.drawMcSubPanel(sideX, matPanelY, sideW, matPanelH);

        if (!controller.hasUpgrades()) {
            showUpgradesList = false;
            fontRenderer.drawStringWithShadow(
                    I18n.format("gui.preview.section.materials"),
                    sideX + 6,
                    matPanelY + 5,
                    PreviewGuiTextures.TEXT_GOLD);
        } else {
            boolean matH = inRect(mx, my, matTabBtnX, listTabY, matTabBtnW, 12);
            PreviewGuiTextures.drawMcButton(
                    matTabBtnX, listTabY, matTabBtnW, 12, matH, !showUpgradesList, false, false);
            PreviewGuiTextures.drawScaledString(
                    fontRenderer,
                    I18n.format("gui.preview.tab.materials"),
                    matTabBtnX + 4,
                    listTabY + 3,
                    0.75f,
                    !showUpgradesList ? PreviewGuiTextures.TEXT_GOLD : PreviewGuiTextures.TEXT_DARK,
                    !showUpgradesList);

            boolean upgH = inRect(mx, my, upgTabBtnX, listTabY, upgTabBtnW, 12);
            PreviewGuiTextures.drawMcButton(upgTabBtnX, listTabY, upgTabBtnW, 12, upgH, showUpgradesList, false, false);
            PreviewGuiTextures.drawScaledString(
                    fontRenderer,
                    I18n.format("gui.preview.tab.upgrades"),
                    upgTabBtnX + 4,
                    listTabY + 3,
                    0.75f,
                    showUpgradesList ? PreviewGuiTextures.TEXT_GOLD : PreviewGuiTextures.TEXT_DARK,
                    showUpgradesList);
        }

        if (!showUpgradesList) {
            List<PreviewMaterials.MaterialEntry> mats = controller.getMaterials();
            int totalRows = Math.max(gridRows, (mats.size() + gridCols - 1) / gridCols);
            int maxScroll = Math.max(0, totalRows - gridRows);
            listScrollRow = Math.max(0, Math.min(listScrollRow, maxScroll));
            PreviewMaterials.ItemStackKey activeKey = controller.getHighlightedMaterialKey();

            for (int r = 0; r < gridRows; r++) {
                for (int c = 0; c < gridCols; c++) {
                    int sx = gridX + c * SLOT_SZ;
                    int sy = gridY + r * SLOT_SZ;
                    int idx = (listScrollRow + r) * gridCols + c;
                    boolean hover = inRect(mx, my, sx, sy, SLOT_SZ, SLOT_SZ);

                    if (idx < mats.size()) {
                        PreviewMaterials.MaterialEntry entry = mats.get(idx);
                        boolean active = controller.isMaterialEntryHighlighted(entry);
                        PreviewGuiTextures.drawSlot(
                                sx, sy, SLOT_SZ, hover, active ? PreviewGuiTextures.SLOT_HIGHLIGHT_GOLD : 0);
                        PreviewGuiTextures.drawItemInSlot(mc, entry.getStack(), sx, sy, SLOT_SZ, entry.getCount());
                        if (entry.isReplaceable()) {
                            Gui.drawRect(sx + 2, sy + 2, sx + 5, sy + 5, PreviewGuiTextures.SLOT_HIGHLIGHT_CYAN);
                        }
                        if (hover) {
                            hoveredJeiStack = entry.getStack();
                            List<String> tips = getItemTooltip(entry.getStack());
                            tips.add(TextFormatting.AQUA + I18n.format("gui.preview.material.count", entry.getCount()));
                            if (entry.isReplaceable()) {
                                tips.add(TextFormatting.YELLOW
                                        + I18n.format("gui.preview.material.replaceable", entry.getVariantCount()));
                            }
                            tips.add((active ? TextFormatting.GOLD : TextFormatting.GRAY)
                                    + I18n.format(
                                            active
                                                    ? "gui.preview.material.unhighlight.tip"
                                                    : "gui.preview.material.highlight.tip"));
                            pendingTooltip = tips;
                        }
                    } else {
                        PreviewGuiTextures.drawSlot(sx, sy, SLOT_SZ, false, 0);
                    }
                }
            }
            renderSidebarScrollbar(maxScroll, mx, my);
        } else {
            List<PreviewUpgrade> upgrades = controller.getUpgrades();
            int totalRows = Math.max(gridRows, (upgrades.size() + gridCols - 1) / gridCols);
            int maxScroll = Math.max(0, totalRows - gridRows);
            listScrollRow = Math.max(0, Math.min(listScrollRow, maxScroll));

            for (int r = 0; r < gridRows; r++) {
                for (int c = 0; c < gridCols; c++) {
                    int sx = gridX + c * SLOT_SZ;
                    int sy = gridY + r * SLOT_SZ;
                    int idx = (listScrollRow + r) * gridCols + c;
                    boolean hover = inRect(mx, my, sx, sy, SLOT_SZ, SLOT_SZ);

                    if (idx < upgrades.size()) {
                        PreviewUpgrade upg = upgrades.get(idx);
                        boolean active = controller.isUpgradeHighlighted(idx);
                        PreviewGuiTextures.drawSlot(
                                sx, sy, SLOT_SZ, hover, active ? PreviewGuiTextures.SLOT_HIGHLIGHT_GREEN : 0);
                        PreviewGuiTextures.drawItemInSlot(mc, upg.descStack(), sx, sy, SLOT_SZ, 1);
                        if (hover) {
                            hoveredJeiStack = upg.descStack();
                            List<String> tips = new ArrayList<>(upg.description());
                            tips.add(I18n.format(
                                    active
                                            ? "gui.preview.button.toggle_upgrade_display.item.disable_overlay.tip"
                                            : "gui.preview.button.toggle_upgrade_display.item.enable_overlay.tip"));
                            pendingTooltip = tips;
                        }
                    } else {
                        PreviewGuiTextures.drawSlot(sx, sy, SLOT_SZ, false, 0);
                    }
                }
            }
            renderSidebarScrollbar(maxScroll, mx, my);
        }
    }

    private void renderSidebarScrollbar(int maxScroll, int mx, int my) {
        PreviewGuiTextures.drawRecessedBox(scrollX, scrollY, scrollW, scrollH, 0xFF757575);
        if (maxScroll <= 0) {
            return;
        }
        int thumbH = Math.max(10, Math.round(scrollH * ((float) gridRows / (gridRows + maxScroll))));
        int thumbY = scrollY + Math.round(((float) listScrollRow / maxScroll) * (scrollH - thumbH));
        boolean hover = draggingScrollbar || inRect(mx, my, scrollX, scrollY, scrollW, scrollH);
        PreviewGuiTextures.drawMcButton(scrollX, thumbY, scrollW, thumbH, hover, draggingScrollbar, false, false);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);

        int closeX = winX + winW - 20;
        int closeY = winY + 5;
        if (mouseButton == 0 && inRect(mouseX, mouseY, closeX, closeY, 14, 14)) {
            closeBackToParent();
            return;
        }

        if (viewport.mouseClicked(mouseX, mouseY, mouseButton)) {
            return;
        }

        if (mouseButton == 0) {
            PreviewViewMode[] modes = {PreviewViewMode.FULL_3D, PreviewViewMode.SINGLE_SLICE, PreviewViewMode.BUILD_UP};
            for (int i = 0; i < 3; i++) {
                int bx = sideX + 6 + i * (modeBtnW + 3);
                if (inRect(mouseX, mouseY, bx, modeBtnY, modeBtnW, 15)) {
                    controller.setViewMode(modes[i]);
                    return;
                }
            }
            if (inRect(mouseX, mouseY, stepMinusX, stepY, 13, 12)) {
                controller.stepLayer(-1);
                return;
            }
            if (inRect(mouseX, mouseY, stepPlusX, stepY, 13, 12)) {
                controller.stepLayer(1);
                return;
            }
            if (inRect(mouseX, mouseY, sliderX, sliderY - 1, sliderW, 12)) {
                draggingHSlider = true;
                applyHorizontalSliderFromX(mouseX, true);
                return;
            }
            if (handleMiniToolbarClick(mouseX, mouseY)) {
                return;
            }
            if (inRect(mouseX, mouseY, sideX + 6, projectBtnY, sideW - 12, projectBtnH)) {
                controller.projectToWorld();
                return;
            }
            if (controller.hasUpgrades()) {
                if (inRect(mouseX, mouseY, matTabBtnX, listTabY, matTabBtnW, 12)) {
                    showUpgradesList = false;
                    listScrollRow = 0;
                    return;
                }
                if (inRect(mouseX, mouseY, upgTabBtnX, listTabY, upgTabBtnW, 12)) {
                    showUpgradesList = true;
                    listScrollRow = 0;
                    return;
                }
            }
            if (inRect(mouseX, mouseY, scrollX, scrollY, scrollW, scrollH)) {
                draggingScrollbar = true;
                applyScrollbarFromY(mouseY);
                return;
            }
        }

        PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
        if (sel != null) {
            if (inRect(mouseX, mouseY, sideX + 6, selPanelY + 16, 20, 20)) {
                PreviewGuiTextures.showJeiFocus(sel.getMainStack(), mouseButton == 0);
                return;
            }
            List<ItemStack> variants = sel.getReplaceableVariants();
            int pageSize = Math.max(1, (sideW - 12) / SLOT_SZ);
            int totalPages = Math.max(1, (variants.size() + pageSize - 1) / pageSize);
            variantPage = Math.max(0, Math.min(variantPage, totalPages - 1));

            if (totalPages > 1 && mouseButton == 0) {
                int btnY = selPanelY + 36;
                if (inRect(mouseX, mouseY, varPrevBtnX, btnY, 10, 10)) {
                    variantPage = Math.max(0, variantPage - 1);
                    return;
                }
                if (inRect(mouseX, mouseY, varNextBtnX, btnY, 10, 10)) {
                    variantPage = Math.min(totalPages - 1, variantPage + 1);
                    return;
                }
            }

            int vy = selPanelY + 47;
            int startIdx = variantPage * pageSize;
            for (int i = 0; i < pageSize; i++) {
                int vIdx = startIdx + i;
                if (vIdx >= variants.size()) {
                    break;
                }
                if (inRect(mouseX, mouseY, sideX + 6 + i * SLOT_SZ, vy, SLOT_SZ, SLOT_SZ)) {
                    PreviewGuiTextures.showJeiFocus(variants.get(vIdx), mouseButton == 0);
                    return;
                }
            }
        }

        for (int r = 0; r < gridRows; r++) {
            for (int c = 0; c < gridCols; c++) {
                int sx = gridX + c * SLOT_SZ;
                int sy = gridY + r * SLOT_SZ;
                if (!inRect(mouseX, mouseY, sx, sy, SLOT_SZ, SLOT_SZ)) {
                    continue;
                }
                int idx = (listScrollRow + r) * gridCols + c;
                if (!showUpgradesList) {
                    List<PreviewMaterials.MaterialEntry> mats = controller.getMaterials();
                    if (idx < mats.size()) {
                        if (mouseButton == 0) {
                            controller.toggleMaterialHighlight(mats.get(idx));
                        } else if (mouseButton == 1) {
                            PreviewGuiTextures.showJeiFocus(mats.get(idx).getStack(), false);
                        }
                        return;
                    }
                } else {
                    List<PreviewUpgrade> upgs = controller.getUpgrades();
                    if (idx < upgs.size()) {
                        if (mouseButton == 0) {
                            controller.toggleUpgradeHighlight(idx);
                        } else if (mouseButton == 1) {
                            PreviewGuiTextures.showJeiFocus(upgs.get(idx).descStack(), false);
                        }
                        return;
                    }
                }
            }
        }
    }

    private boolean handleMiniToolbarClick(int mx, int my) {
        int bs = 16;
        if (my < miniBarY || my >= miniBarY + bs) {
            return false;
        }
        int bx = sideX + 6;
        if (mx >= bx && mx < bx + bs) {
            controller.resetCamera();
            return true;
        }
        bx += bs + 3;
        if (mx >= bx && mx < bx + bs) {
            controller.setHighlightController(!controller.isHighlightController());
            return true;
        }
        bx += bs + 3;
        if (mx >= bx && mx < bx + bs) {
            controller.setStructureFormed(!controller.isStructureFormed());
            return true;
        }
        bx += bs + 3;
        if (mx >= bx && mx < bx + bs) {
            controller.setCycleBlocks(!controller.isCycleBlocks());
            return true;
        }
        if (controller.hasDynamicPatterns()) {
            bx += bs + 6;
            if (mx >= bx && mx < bx + bs) {
                controller.adjustDynamicPatternSize(-1);
                return true;
            }
            bx += bs + 2;
            if (mx >= bx && mx < bx + bs) {
                controller.adjustDynamicPatternSize(1);
                return true;
            }
        }
        return false;
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        if (draggingHSlider) {
            draggingHSlider = false;
            controller.setLayerSliderDragging(false);
        }
        draggingScrollbar = false;
        viewport.mouseReleased(mouseX, mouseY);
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0) {
            return;
        }
        int mx = Mouse.getEventX() * width / mc.displayWidth;
        int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        if (viewport.mouseScrolled(mx, my, wheel)) {
            return;
        }
        if (inRect(mx, my, sideX, matPanelY, sideW, matPanelH)) {
            int maxScroll = getListMaxScroll();
            listScrollRow = Math.max(0, Math.min(maxScroll, listScrollRow + (wheel > 0 ? -1 : 1)));
        } else if (inRect(mx, my, sideX, selPanelY, sideW, selPanelH)) {
            PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
            if (sel != null) {
                int pageSize = Math.max(1, (sideW - 12) / SLOT_SZ);
                int totalPages = (sel.getReplaceableVariants().size() + pageSize - 1) / pageSize;
                if (totalPages > 1) {
                    variantPage = Math.max(0, Math.min(totalPages - 1, variantPage + (wheel > 0 ? -1 : 1)));
                }
            }
        } else if (inRect(mx, my, sideX, ctrlPanelY, sideW, ctrlPanelH)) {
            controller.stepLayer(wheel > 0 ? 1 : -1);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            closeBackToParent();
            return;
        }
        if (!hoveredJeiStack.isEmpty() && PreviewGuiTextures.handleJeiKeyTyped(hoveredJeiStack, keyCode)) {
            return;
        }
        if (keyCode == Keyboard.KEY_R) {
            controller.resetCamera();
            return;
        }
        if (keyCode == Keyboard.KEY_UP || keyCode == Keyboard.KEY_W) {
            controller.stepLayer(1);
            return;
        }
        if (keyCode == Keyboard.KEY_DOWN || keyCode == Keyboard.KEY_S) {
            controller.stepLayer(-1);
            return;
        }
        if (keyCode == Keyboard.KEY_SPACE) {
            controller.setCycleBlocks(!controller.isCycleBlocks());
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    protected void closeBackToParent() {
        mc.displayGuiScreen(parentScreen);
    }

    private void handleActiveDrags(int mx, int my) {
        if (draggingHSlider) {
            if (!Mouse.isButtonDown(0)) {
                draggingHSlider = false;
                controller.setLayerSliderDragging(false);
            } else {
                applyHorizontalSliderFromX(mx, true);
            }
        }
        if (draggingScrollbar) {
            if (!Mouse.isButtonDown(0)) {
                draggingScrollbar = false;
            } else {
                applyScrollbarFromY(my);
            }
        }
    }

    private void applyHorizontalSliderFromX(int mx, boolean dragging) {
        float frac = (float) (mx - sliderX) / (float) Math.max(1, sliderW);
        frac = Math.max(0.0f, Math.min(1.0f, frac));
        int minY = controller.getMinPatternY();
        int maxY = controller.getMaxPatternY();
        int targetY = minY + Math.round(frac * (maxY - minY));
        controller.setCurrentLayerPatternY(targetY, dragging);
    }

    private void applyScrollbarFromY(int my) {
        int maxScroll = getListMaxScroll();
        float frac = (float) (my - scrollY) / (float) Math.max(1, scrollH);
        frac = Math.max(0.0f, Math.min(1.0f, frac));
        listScrollRow = Math.round(frac * maxScroll);
    }

    private int getListMaxScroll() {
        int count = showUpgradesList
                ? controller.getUpgrades().size()
                : controller.getMaterials().size();
        int totalRows = Math.max(gridRows, (count + gridCols - 1) / gridCols);
        return Math.max(0, totalRows - gridRows);
    }

    private List<String> getItemTooltip(ItemStack stack) {
        if (stack.isEmpty()) {
            return new ArrayList<>();
        }
        ITooltipFlag flag = mc.gameSettings.advancedItemTooltips
                ? ITooltipFlag.TooltipFlags.ADVANCED
                : ITooltipFlag.TooltipFlags.NORMAL;
        return new ArrayList<>(stack.getTooltip(mc.player, flag));
    }

    private static boolean inRect(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }
}
