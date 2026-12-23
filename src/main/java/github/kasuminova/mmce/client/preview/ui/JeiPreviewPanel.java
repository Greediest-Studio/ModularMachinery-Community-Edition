package github.kasuminova.mmce.client.preview.ui;

import github.kasuminova.mmce.client.gui.util.MousePos;
import github.kasuminova.mmce.client.gui.util.RenderPos;
import github.kasuminova.mmce.client.gui.util.RenderSize;
import github.kasuminova.mmce.client.gui.widget.base.DynamicWidget;
import github.kasuminova.mmce.client.gui.widget.base.WidgetGui;
import github.kasuminova.mmce.client.preview.data.MaterialAggregator;
import github.kasuminova.mmce.client.preview.state.PreviewSceneCache;
import github.kasuminova.mmce.client.preview.state.PreviewSceneController;
import github.kasuminova.mmce.client.preview.state.PreviewViewMode;
import github.kasuminova.mmce.client.util.UpgradeIngredient;
import hellfirepvp.modularmachinery.client.gui.GuiScreenBlueprint;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import org.lwjgl.input.Mouse;

import javax.annotation.Nonnull;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Compact 184x220 native 1.12.2 MC-styled multiblock preview panel embedded inside JEI / HEI.
 * <p>
 * Layout:
 * <ul>
 *     <li>Top bar (20px): controller icon, machine name, hoverable dimension badge, fullscreen expand button.</li>
 *     <li>Center (132px): clutter-free 142x132 3D viewport + 15px side toolbar + 15px vertical Y-axis slider.</li>
 *     <li>Bottom (62px): classic 3-tab strip (Materials / Inspect / Upgrades) + 2x9 recessed slot grid & scrollbar.</li>
 * </ul>
 */
public final class JeiPreviewPanel extends DynamicWidget {
    public static final int PANEL_WIDTH  = 184;
    public static final int PANEL_HEIGHT = 220;

    private static final int TAB_MATERIALS = 0;
    private static final int TAB_INSPECT   = 1;
    private static final int TAB_UPGRADES  = 2;

    // Layout constants (local 184x220 coords)
    private static final int VP_X = 4, VP_Y = 21, VP_W = 142, VP_H = 132;
    private static final int TB_X = 148, TB_BTN_SIZE = 15, TB_GAP = 2;
    private static final int EXPAND_X = 166, EXPAND_Y = 3, EXPAND_W = 14, EXPAND_H = 14;

    private static final int SLIDER_COL_X = 165, SLIDER_COL_W = 15;
    private static final int SLIDER_TRACK_X = 170, SLIDER_TRACK_Y = 33, SLIDER_TRACK_W = 5, SLIDER_TRACK_H = 104;
    private static final int MODE_BTN_X = 166, MODE_BTN_Y = 140, MODE_BTN_W = 13, MODE_BTN_H = 12;

    private static final int TAB_Y = 156, TAB_H = 13;
    private static final int CONTENT_X = 4, CONTENT_Y = 169, CONTENT_W = 176, CONTENT_H = 47;
    private static final int GRID_X = 6, GRID_Y = 174, SLOT_SIZE = 18, GRID_COLS = 9, GRID_ROWS = 2;
    private static final int SCROLL_X = 170, SCROLL_Y = 174, SCROLL_W = 7, SCROLL_H = 36;

    private final DynamicMachine         machine;
    private final PreviewSceneController controller;
    private final PreviewViewportWidget  viewport;

    private int     activeTab           = TAB_MATERIALS;
    private int     materialScrollRow   = 0;
    private int     upgradeScrollRow    = 0;
    private int     variantPage         = 0;
    private BlockPos lastInspectedPos   = null;
    private int     varPrevBtnX         = 0;
    private int     varNextBtnX         = 0;
    private boolean draggingYSlider     = false;
    private boolean draggingScrollbar   = false;

    // Computed each render for accurate hit-testing & hover tooltips
    private int       dimBadgeX = 122;
    private int       dimBadgeW = 40;
    private ItemStack hoveredJeiStack = ItemStack.EMPTY;

    public JeiPreviewPanel(@Nonnull DynamicMachine machine) {
        this.machine = machine;
        this.controller = PreviewSceneCache.getOrCreate(machine);
        this.viewport = new PreviewViewportWidget(controller, false);
        this.viewport.setBounds(VP_X, VP_Y, VP_W, VP_H);
        this.viewport.setOnBlockPicked(picked -> {
            if (picked != null) {
                activeTab = TAB_INSPECT;
                variantPage = 0;
            }
        });
        setWidthHeight(PANEL_WIDTH, PANEL_HEIGHT);
    }

    @Nonnull
    public PreviewSceneController getController() {
        return controller;
    }

    @Override
    public void update(WidgetGui gui) {
        // Tick cleanup of expired scenes periodically
        PreviewSceneCache.tickCleanup();
    }

    @Override
    public void render(WidgetGui gui, RenderSize renderSize, RenderPos renderPos, MousePos mousePos) {
        Minecraft mc = Minecraft.getMinecraft();
        FontRenderer font = mc.fontRenderer;
        int mx = mousePos.mouseX();
        int my = mousePos.mouseY();

        // Advance render-frame uploads, smooth camera, cycling
        controller.tickRenderFrame();

        // Handle active slider drags smoothly at render framerate
        handleActiveSliderDrags(my);

        // 1. Main classic MC panel background (184x220)
        PreviewGuiTextures.drawMcPanel(0, 0, PANEL_WIDTH, PANEL_HEIGHT);

        // 2. Top Info Bar (20px)
        renderTopBar(mc, font, mx, my);

        // 3. 3D Blueprint Viewport
        int absX = gui.getGuiLeft() + renderPos.posX() + VP_X;
        int absY = gui.getGuiTop() + renderPos.posY() + VP_Y;
        viewport.render(absX, absY, VP_X, VP_Y, font);

        // 4. Right Side Toolbar (5 icons + dynamic size +/-)
        renderToolbar(mx, my);

        // 5. Far-Right Vertical Y-Axis Slider & Mode Switcher
        renderVerticalYSlider(font, mx, my);

        // 6. Bottom 3-Tab Strip & Content Area
        hoveredJeiStack = ItemStack.EMPTY;
        renderBottomTabsAndContent(mc, font, mx, my);
    }

    private void renderTopBar(Minecraft mc, FontRenderer font, int mx, int my) {
        // Controller icon (16x16)
        PreviewGuiTextures.drawItemInSlot(mc, controller.getControllerIconStack(), 3, 2, 16, 1);

        // Fullscreen expand button [⤢]
        boolean expandHover = inRect(mx, my, EXPAND_X, EXPAND_Y, EXPAND_W, EXPAND_H);
        PreviewGuiTextures.drawMcButton(EXPAND_X, EXPAND_Y, EXPAND_W, EXPAND_H, expandHover, false, false, false);
        PreviewGuiTextures.drawIcon(PreviewGuiTextures.ICON_EXPAND_X, PreviewGuiTextures.ICON_EXPAND_Y,
            EXPAND_X + 2, EXPAND_Y + 2, 10);

        // Dimension badge (e.g. 160x160x160)
        String dimText = controller.getDimensionBadgeText();
        float dimScale = 0.68f;
        int textW = Math.round(font.getStringWidth(dimText) * dimScale);
        dimBadgeW = Math.max(26, Math.min(54, textW + 6));
        dimBadgeX = EXPAND_X - dimBadgeW - 3;
        boolean dimHover = inRect(mx, my, dimBadgeX, 4, dimBadgeW, 12);
        PreviewGuiTextures.drawRecessedBox(dimBadgeX, 4, dimBadgeW, 12, dimHover ? 0xFF9C9C9C : 0xFFB4B4B4);
        PreviewGuiTextures.drawScaledString(
            font, dimText,
            dimBadgeX + (dimBadgeW - textW) / 2.0f,
            7.5f,
            dimScale,
            0xFF222222,
            false
        );

        // Machine name (trimmed cleanly before dimension badge)
        int nameX = 22;
        int maxNameW = Math.max(20, dimBadgeX - nameX - 3);
        String name = PreviewGuiTextures.trimWithEllipsis(font, machine.getLocalizedName(), maxNameW);
        font.drawString(name, nameX, 6, PreviewGuiTextures.TEXT_DARK);
    }

    private void renderToolbar(int mx, int my) {
        int y = 22;
        // 0: Reset View
        boolean h0 = inRect(mx, my, TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE);
        PreviewGuiTextures.drawMcButton(TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE, h0, false, false, false);
        PreviewGuiTextures.drawIcon(PreviewGuiTextures.ICON_RESET_X, PreviewGuiTextures.ICON_RESET_Y, TB_X + 2, y + 2, 11);

        // 1: Controller X-Ray Highlight
        y += TB_BTN_SIZE + TB_GAP;
        boolean h1 = inRect(mx, my, TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE);
        boolean ctrlOn = controller.isHighlightController();
        PreviewGuiTextures.drawMcButton(TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE, h1, ctrlOn, false, false);
        PreviewGuiTextures.drawIcon(
            ctrlOn ? PreviewGuiTextures.ICON_TARGET_ON_X : PreviewGuiTextures.ICON_TARGET_OFF_X,
            ctrlOn ? PreviewGuiTextures.ICON_TARGET_ON_Y : PreviewGuiTextures.ICON_TARGET_OFF_Y,
            TB_X + 2, y + 2, 11
        );

        // 2: Formed / Unformed Toggle
        y += TB_BTN_SIZE + TB_GAP;
        boolean h2 = inRect(mx, my, TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE);
        boolean formed = controller.isStructureFormed();
        PreviewGuiTextures.drawMcButton(TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE, h2, formed, false, false);
        PreviewGuiTextures.drawIcon(
            formed ? PreviewGuiTextures.ICON_FORMED_ON_X : PreviewGuiTextures.ICON_FORMED_OFF_X,
            formed ? PreviewGuiTextures.ICON_FORMED_ON_Y : PreviewGuiTextures.ICON_FORMED_OFF_Y,
            TB_X + 2, y + 2, 11
        );

        // 3: Cycle Replaceable Blocks
        y += TB_BTN_SIZE + TB_GAP;
        boolean h3 = inRect(mx, my, TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE);
        boolean cycle = controller.isCycleBlocks();
        PreviewGuiTextures.drawMcButton(TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE, h3, cycle, false, false);
        PreviewGuiTextures.drawIcon(
            cycle ? PreviewGuiTextures.ICON_CYCLE_ON_X : PreviewGuiTextures.ICON_CYCLE_OFF_X,
            cycle ? PreviewGuiTextures.ICON_CYCLE_ON_Y : PreviewGuiTextures.ICON_CYCLE_OFF_Y,
            TB_X + 2, y + 2, 11
        );

        // 4: Project to World (Blue-accent MC button)
        y += TB_BTN_SIZE + TB_GAP;
        boolean h4 = inRect(mx, my, TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE);
        PreviewGuiTextures.drawMcButton(TB_X, y, TB_BTN_SIZE, TB_BTN_SIZE, h4, false, true, false);
        PreviewGuiTextures.drawIcon(PreviewGuiTextures.ICON_PROJECT_X, PreviewGuiTextures.ICON_PROJECT_Y, TB_X + 2, y + 2, 11);

        // Dynamic Pattern [+] / [-] if applicable
        if (controller.hasDynamicPatterns()) {
            boolean hp = inRect(mx, my, TB_X, 121, TB_BTN_SIZE, 14);
            PreviewGuiTextures.drawMcButton(TB_X, 121, TB_BTN_SIZE, 14, hp, false, false,
                controller.getDynamicPatternSize() >= controller.getDynamicPatternMaxSize());
            PreviewGuiTextures.drawIcon(PreviewGuiTextures.ICON_PLUS_X, PreviewGuiTextures.ICON_PLUS_Y, TB_X + 3, 123, 9);

            boolean hm = inRect(mx, my, TB_X, 137, TB_BTN_SIZE, 14);
            PreviewGuiTextures.drawMcButton(TB_X, 137, TB_BTN_SIZE, 14, hm, false, false,
                controller.getDynamicPatternSize() <= controller.getDynamicPatternMinSize());
            PreviewGuiTextures.drawIcon(PreviewGuiTextures.ICON_MINUS_X, PreviewGuiTextures.ICON_MINUS_Y, TB_X + 3, 139, 9);
        }
    }

    private void renderVerticalYSlider(FontRenderer font, int mx, int my) {
        PreviewViewMode mode = controller.getViewMode();
        int curDisplay = mode == PreviewViewMode.FULL_3D
            ? controller.getTotalLayers()
            : controller.getCurrentLayerDisplayIndex();

        // Top compact "Y:160" label
        String yLabel = "Y:" + curDisplay;
        float scale = 0.58f;
        int lw = Math.round(font.getStringWidth(yLabel) * scale);
        PreviewGuiTextures.drawScaledString(
            font, yLabel,
            SLIDER_COL_X + (SLIDER_COL_W - lw) / 2.0f,
            24.0f,
            scale,
            mode == PreviewViewMode.FULL_3D ? PreviewGuiTextures.TEXT_DARK : 0xFF156680,
            false
        );

        // Recessed vertical track
        PreviewGuiTextures.drawRecessedBox(SLIDER_TRACK_X, SLIDER_TRACK_Y, SLIDER_TRACK_W, SLIDER_TRACK_H, 0xFF6B6B6B);

        int minY = controller.getMinPatternY();
        int maxY = controller.getMaxPatternY();
        int span = Math.max(1, maxY - minY);
        float frac = mode == PreviewViewMode.FULL_3D
            ? 1.0f
            : (float) (controller.getCurrentLayerPatternY() - minY) / (float) span;
        frac = Math.max(0.0f, Math.min(1.0f, frac));

        int knobH = 7;
        int knobTravel = SLIDER_TRACK_H - knobH;
        int knobY = SLIDER_TRACK_Y + Math.round((1.0f - frac) * knobTravel);

        // Cyan fill below handle in Build-Up mode
        if (mode == PreviewViewMode.BUILD_UP) {
            int fillTop = knobY + knobH / 2;
            int fillBot = SLIDER_TRACK_Y + SLIDER_TRACK_H - 1;
            if (fillBot > fillTop) {
                Gui.drawRect(SLIDER_TRACK_X + 1, fillTop, SLIDER_TRACK_X + SLIDER_TRACK_W - 1, fillBot, PreviewGuiTextures.PROGRESS_CYAN);
            }
        } else if (mode == PreviewViewMode.SINGLE_SLICE) {
            Gui.drawRect(SLIDER_TRACK_X + 1, knobY, SLIDER_TRACK_X + SLIDER_TRACK_W - 1, knobY + knobH, PreviewGuiTextures.PROGRESS_CYAN);
        }

        // Beveled MC slider knob
        boolean knobHover = draggingYSlider || inRect(mx, my, SLIDER_COL_X, SLIDER_TRACK_Y, SLIDER_COL_W, SLIDER_TRACK_H);
        PreviewGuiTextures.drawMcButton(SLIDER_COL_X + 1, knobY, SLIDER_COL_W - 2, knobH, knobHover, draggingYSlider, false, false);

        // Bottom mode icon button
        boolean modeHover = inRect(mx, my, MODE_BTN_X, MODE_BTN_Y, MODE_BTN_W, MODE_BTN_H);
        PreviewGuiTextures.drawMcButton(MODE_BTN_X, MODE_BTN_Y, MODE_BTN_W, MODE_BTN_H, modeHover, mode != PreviewViewMode.FULL_3D, false, false);
        int iconX = mode == PreviewViewMode.FULL_3D ? PreviewGuiTextures.ICON_MODE_3D_X
            : (mode == PreviewViewMode.BUILD_UP ? PreviewGuiTextures.ICON_MODE_BUILDUP_X : PreviewGuiTextures.ICON_MODE_SLICE_X);
        int iconY = mode == PreviewViewMode.FULL_3D ? PreviewGuiTextures.ICON_MODE_3D_Y
            : (mode == PreviewViewMode.BUILD_UP ? PreviewGuiTextures.ICON_MODE_BUILDUP_Y : PreviewGuiTextures.ICON_MODE_SLICE_Y);
        PreviewGuiTextures.drawIcon(iconX, iconY, MODE_BTN_X + 2, MODE_BTN_Y + 1, 9);
    }

    private void renderBottomTabsAndContent(Minecraft mc, FontRenderer font, int mx, int my) {
        boolean hasUpgrades = controller.hasUpgrades();
        boolean hasSelection = controller.getSelectedBlock() != null;

        // Content box frame first so active tab overlaps its top border seamlessly
        PreviewGuiTextures.drawBeveledBox(CONTENT_X, CONTENT_Y, CONTENT_W, CONTENT_H,
            PreviewGuiTextures.PANEL_BG, PreviewGuiTextures.PANEL_HI, PreviewGuiTextures.PANEL_SH, PreviewGuiTextures.PANEL_OUTER);

        String t0 = I18n.format("gui.preview.tab.materials");
        String t1 = I18n.format("gui.preview.tab.inspect");
        String t2 = I18n.format("gui.preview.tab.upgrades");

        PreviewGuiTextures.drawMcTab(4, TAB_Y, 59, TAB_H, t0,
            activeTab == TAB_MATERIALS, inRect(mx, my, 4, TAB_Y, 59, TAB_H), false,
            controller.getHighlightedMaterialKey() != null, font);
        PreviewGuiTextures.drawMcTab(63, TAB_Y, 58, TAB_H, t1,
            activeTab == TAB_INSPECT, inRect(mx, my, 63, TAB_Y, 58, TAB_H), false,
            hasSelection, font);
        PreviewGuiTextures.drawMcTab(121, TAB_Y, 59, TAB_H, t2,
            activeTab == TAB_UPGRADES, inRect(mx, my, 121, TAB_Y, 59, TAB_H), !hasUpgrades,
            false, font);

        if (activeTab == TAB_MATERIALS) {
            renderMaterialsGrid(mc, font, mx, my);
        } else if (activeTab == TAB_INSPECT) {
            renderInspectTab(mc, font, mx, my);
        } else {
            renderUpgradesGrid(mc, font, mx, my);
        }
    }

    private void renderMaterialsGrid(Minecraft mc, FontRenderer font, int mx, int my) {
        List<MaterialAggregator.MaterialEntry> mats = controller.getMaterials();
        int totalRows = Math.max(GRID_ROWS, (mats.size() + GRID_COLS - 1) / GRID_COLS);
        int maxScroll = Math.max(0, totalRows - GRID_ROWS);
        materialScrollRow = Math.max(0, Math.min(materialScrollRow, maxScroll));

        MaterialAggregator.ItemStackKey activeKey = controller.getHighlightedMaterialKey();

        for (int r = 0; r < GRID_ROWS; r++) {
            for (int c = 0; c < GRID_COLS; c++) {
                int sx = GRID_X + c * SLOT_SIZE;
                int sy = GRID_Y + r * SLOT_SIZE;
                int idx = (materialScrollRow + r) * GRID_COLS + c;
                boolean hover = inRect(mx, my, sx, sy, SLOT_SIZE, SLOT_SIZE);

                if (idx < mats.size()) {
                    MaterialAggregator.MaterialEntry entry = mats.get(idx);
                    boolean highlighted = controller.isMaterialEntryHighlighted(entry);
                    PreviewGuiTextures.drawSlot(sx, sy, SLOT_SIZE, hover,
                        highlighted ? PreviewGuiTextures.SLOT_HIGHLIGHT_GOLD : 0);
                    PreviewGuiTextures.drawItemInSlot(mc, entry.getStack(), sx, sy, SLOT_SIZE, entry.getCount());
                    if (entry.isReplaceable()) {
                        Gui.drawRect(sx + 2, sy + 2, sx + 5, sy + 5, PreviewGuiTextures.SLOT_HIGHLIGHT_CYAN);
                    }
                    if (hover) {
                        hoveredJeiStack = entry.getStack();
                    }
                } else {
                    PreviewGuiTextures.drawSlot(sx, sy, SLOT_SIZE, false, 0);
                }
            }
        }

        renderGridScrollbar(materialScrollRow, maxScroll, mx, my);
    }

    private void renderInspectTab(Minecraft mc, FontRenderer font, int mx, int my) {
        PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
        if (sel == null) {
            String msg = I18n.format("gui.preview.inspect.empty");
            float scale = 0.80f;
            int w = Math.round(font.getStringWidth(msg) * scale);
            PreviewGuiTextures.drawScaledString(font, msg,
                CONTENT_X + (CONTENT_W - w) / 2.0f,
                CONTENT_Y + 19.0f,
                scale,
                PreviewGuiTextures.TEXT_MUTED,
                false);
            return;
        }

        // Reset variant page when selected block position changes
        BlockPos curSelPos = sel.getWorldPos();
        if (!curSelPos.equals(lastInspectedPos)) {
            lastInspectedPos = curSelPos;
            variantPage = 0;
        }

        // Main selected block slot
        int mainX = 8, mainY = 174;
        boolean mainHover = inRect(mx, my, mainX, mainY, SLOT_SIZE, SLOT_SIZE);
        PreviewGuiTextures.drawSlot(mainX, mainY, SLOT_SIZE, mainHover, PreviewGuiTextures.SLOT_HIGHLIGHT_GREEN);
        PreviewGuiTextures.drawItemInSlot(mc, sel.getMainStack(), mainX, mainY, SLOT_SIZE, 1);
        if (mainHover) {
            hoveredJeiStack = sel.getMainStack();
        }

        // Block name & relative coordinates
        BlockPos rel = sel.getRelativePos();
        String coordStr = String.format("(%+d, %+d, %+d)", rel.getX(), rel.getY(), rel.getZ());
        String name = PreviewGuiTextures.trimWithEllipsis(font, sel.getDisplayName(), 142);
        PreviewGuiTextures.drawScaledString(font, name, 30.0f, 175.0f, 0.82f, 0xFF222222, false);
        PreviewGuiTextures.drawScaledString(font, coordStr, 30.0f, 185.0f, 0.74f, 0xFF156C7A, false);

        // Replaceable variants row (full 9 slots, paged via [<] range [>] on header line)
        List<ItemStack> variants = sel.getReplaceableVariants();
        if (variants.isEmpty()) {
            String noVar = I18n.format("gui.preview.inspect.no_variants");
            PreviewGuiTextures.drawScaledString(font, noVar, 8.0f, 198.0f, 0.74f, PreviewGuiTextures.TEXT_MUTED, false);
        } else {
            int pageSize = GRID_COLS;
            int totalPages = (variants.size() + pageSize - 1) / pageSize;
            variantPage = Math.max(0, Math.min(variantPage, totalPages - 1));
            int startIdx = variantPage * pageSize;
            int endIdx = Math.min(variants.size(), startIdx + pageSize);

            if (totalPages > 1) {
                int btnW = 10, btnH = 10, btnY = 183;
                String rangeStr = (startIdx + 1) + "-" + endIdx + "/" + variants.size();
                float rScale = 0.68f;
                int rw = Math.round(font.getStringWidth(rangeStr) * rScale);

                varNextBtnX = CONTENT_X + CONTENT_W - btnW - 4;
                int textX = varNextBtnX - rw - 2;
                varPrevBtnX = textX - btnW - 2;

                boolean prevDis = variantPage <= 0;
                boolean nextDis = variantPage >= totalPages - 1;
                boolean prevH = !prevDis && inRect(mx, my, varPrevBtnX, btnY, btnW, btnH);
                boolean nextH = !nextDis && inRect(mx, my, varNextBtnX, btnY, btnW, btnH);

                PreviewGuiTextures.drawMcButton(varPrevBtnX, btnY, btnW, btnH, prevH, false, false, prevDis);
                PreviewGuiTextures.drawScaledString(font, "<", varPrevBtnX + 3.0f, btnY + 2.0f, 0.72f, prevDis ? 0xFF707070 : 0xFF202020, false);

                PreviewGuiTextures.drawScaledString(font, rangeStr, textX, btnY + 2.5f, rScale, 0xFF156C7A, false);

                PreviewGuiTextures.drawMcButton(varNextBtnX, btnY, btnW, btnH, nextH, false, false, nextDis);
                PreviewGuiTextures.drawScaledString(font, ">", varNextBtnX + 3.0f, btnY + 2.0f, 0.72f, nextDis ? 0xFF707070 : 0xFF202020, false);
            }

            int vy = 195;
            for (int i = 0; i < pageSize; i++) {
                int vIdx = startIdx + i;
                if (vIdx >= variants.size()) {
                    break;
                }
                int vx = GRID_X + i * SLOT_SIZE;
                boolean vh = inRect(mx, my, vx, vy, SLOT_SIZE, SLOT_SIZE);
                PreviewGuiTextures.drawSlot(vx, vy, SLOT_SIZE, vh, 0);
                PreviewGuiTextures.drawItemInSlot(mc, variants.get(vIdx), vx, vy, SLOT_SIZE, 1);
                if (vh) {
                    hoveredJeiStack = variants.get(vIdx);
                }
            }
        }
    }

    private void renderUpgradesGrid(Minecraft mc, FontRenderer font, int mx, int my) {
        List<UpgradeIngredient> upgrades = controller.getUpgrades();
        if (upgrades.isEmpty()) {
            String msg = I18n.format("gui.preview.upgrades.empty");
            float scale = 0.80f;
            int w = Math.round(font.getStringWidth(msg) * scale);
            PreviewGuiTextures.drawScaledString(font, msg,
                CONTENT_X + (CONTENT_W - w) / 2.0f,
                CONTENT_Y + 19.0f,
                scale,
                PreviewGuiTextures.TEXT_MUTED,
                false);
            return;
        }

        int totalRows = Math.max(GRID_ROWS, (upgrades.size() + GRID_COLS - 1) / GRID_COLS);
        int maxScroll = Math.max(0, totalRows - GRID_ROWS);
        upgradeScrollRow = Math.max(0, Math.min(upgradeScrollRow, maxScroll));

        for (int r = 0; r < GRID_ROWS; r++) {
            for (int c = 0; c < GRID_COLS; c++) {
                int sx = GRID_X + c * SLOT_SIZE;
                int sy = GRID_Y + r * SLOT_SIZE;
                int idx = (upgradeScrollRow + r) * GRID_COLS + c;
                boolean hover = inRect(mx, my, sx, sy, SLOT_SIZE, SLOT_SIZE);

                if (idx < upgrades.size()) {
                    UpgradeIngredient upg = upgrades.get(idx);
                    boolean active = controller.isUpgradeHighlighted(idx);
                    PreviewGuiTextures.drawSlot(sx, sy, SLOT_SIZE, hover,
                        active ? PreviewGuiTextures.SLOT_HIGHLIGHT_GREEN : 0);
                    PreviewGuiTextures.drawItemInSlot(mc, upg.descStack(), sx, sy, SLOT_SIZE, 1);
                    if (hover) {
                        hoveredJeiStack = upg.descStack();
                    }
                } else {
                    PreviewGuiTextures.drawSlot(sx, sy, SLOT_SIZE, false, 0);
                }
            }
        }
        renderGridScrollbar(upgradeScrollRow, maxScroll, mx, my);
    }

    private void renderGridScrollbar(int scrollRow, int maxScroll, int mx, int my) {
        PreviewGuiTextures.drawRecessedBox(SCROLL_X, SCROLL_Y, SCROLL_W, SCROLL_H, 0xFF7B7B7B);
        if (maxScroll <= 0) {
            return;
        }
        int thumbH = Math.max(8, Math.round(SCROLL_H * ((float) GRID_ROWS / (GRID_ROWS + maxScroll))));
        int travel = SCROLL_H - thumbH;
        int thumbY = SCROLL_Y + Math.round(((float) scrollRow / maxScroll) * travel);
        boolean hover = draggingScrollbar || inRect(mx, my, SCROLL_X, SCROLL_Y, SCROLL_W, SCROLL_H);
        PreviewGuiTextures.drawMcButton(SCROLL_X, thumbY, SCROLL_W, thumbH, hover, draggingScrollbar, false, false);
    }

    // ---- Input Handling ----

    @Override
    public boolean onMouseClick(MousePos mousePos, RenderPos renderPos, int mouseButton) {
        int mx = mousePos.mouseX();
        int my = mousePos.mouseY();

        // 1. Expand to Fullscreen Blueprint Inspector
        if (mouseButton == 0 && inRect(mx, my, EXPAND_X, EXPAND_Y, EXPAND_W, EXPAND_H)) {
            GuiScreen parent = Minecraft.getMinecraft().currentScreen;
            Minecraft.getMinecraft().displayGuiScreen(new GuiScreenBlueprint(machine, parent));
            return true;
        }

        // 2. 3D Viewport orbit/pan/pick
        if (viewport.mouseClicked(mx, my, mouseButton)) {
            return true;
        }

        // 3. Right Toolbar
        if (mouseButton == 0 && handleToolbarClick(mx, my)) {
            return true;
        }

        // 4. Vertical Y Slider & Mode Button
        if (mouseButton == 0) {
            if (inRect(mx, my, SLIDER_COL_X, 21, SLIDER_COL_W, 11) || inRect(mx, my, MODE_BTN_X, MODE_BTN_Y, MODE_BTN_W, MODE_BTN_H)) {
                controller.cycleViewMode();
                return true;
            }
            if (inRect(mx, my, SLIDER_COL_X, SLIDER_TRACK_Y, SLIDER_COL_W, SLIDER_TRACK_H)) {
                draggingYSlider = true;
                applyVerticalSliderFromY(my, true);
                return true;
            }
        }

        // 5. Bottom Tab Switching
        if (mouseButton == 0 && my >= TAB_Y && my < TAB_Y + TAB_H) {
            if (mx >= 4 && mx < 63) {
                activeTab = TAB_MATERIALS;
                return true;
            }
            if (mx >= 63 && mx < 121) {
                activeTab = TAB_INSPECT;
                return true;
            }
            if (mx >= 121 && mx < 180 && controller.hasUpgrades()) {
                activeTab = TAB_UPGRADES;
                return true;
            }
        }

        // 6. Scrollbar click/drag
        if (mouseButton == 0 && (activeTab == TAB_MATERIALS || activeTab == TAB_UPGRADES)
            && inRect(mx, my, SCROLL_X, SCROLL_Y, SCROLL_W, SCROLL_H)) {
            draggingScrollbar = true;
            applyScrollbarFromY(my);
            return true;
        }

        // 7. Bottom Tab Slot Clicks
        return handleBottomSlotClick(mx, my, mouseButton);
    }

    private boolean handleToolbarClick(int mx, int my) {
        if (mx < TB_X || mx >= TB_X + TB_BTN_SIZE) {
            return false;
        }
        int y = 22;
        if (my >= y && my < y + TB_BTN_SIZE) {
            controller.resetCamera();
            return true;
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            controller.setHighlightController(!controller.isHighlightController());
            return true;
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            controller.setStructureFormed(!controller.isStructureFormed());
            return true;
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            controller.setCycleBlocks(!controller.isCycleBlocks());
            return true;
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            controller.projectToWorld();
            return true;
        }
        if (controller.hasDynamicPatterns()) {
            if (my >= 121 && my < 135) {
                controller.adjustDynamicPatternSize(1);
                return true;
            }
            if (my >= 137 && my < 151) {
                controller.adjustDynamicPatternSize(-1);
                return true;
            }
        }
        return false;
    }

    private boolean handleBottomSlotClick(int mx, int my, int mouseButton) {
        if (activeTab == TAB_MATERIALS) {
            List<MaterialAggregator.MaterialEntry> mats = controller.getMaterials();
            for (int r = 0; r < GRID_ROWS; r++) {
                for (int c = 0; c < GRID_COLS; c++) {
                    int sx = GRID_X + c * SLOT_SIZE;
                    int sy = GRID_Y + r * SLOT_SIZE;
                    if (!inRect(mx, my, sx, sy, SLOT_SIZE, SLOT_SIZE)) {
                        continue;
                    }
                    int idx = (materialScrollRow + r) * GRID_COLS + c;
                    if (idx < mats.size()) {
                        MaterialAggregator.MaterialEntry entry = mats.get(idx);
                        if (mouseButton == 0) {
                            controller.toggleMaterialHighlight(entry);
                        } else if (mouseButton == 1) {
                            PreviewGuiTextures.showJeiFocus(entry.getStack(), false);
                        }
                        return true;
                    }
                }
            }
        } else if (activeTab == TAB_INSPECT) {
            PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
            if (sel != null) {
                if (inRect(mx, my, 8, 174, SLOT_SIZE, SLOT_SIZE)) {
                    PreviewGuiTextures.showJeiFocus(sel.getMainStack(), mouseButton == 0);
                    return true;
                }
                List<ItemStack> variants = sel.getReplaceableVariants();
                int pageSize = GRID_COLS;
                int totalPages = Math.max(1, (variants.size() + pageSize - 1) / pageSize);
                variantPage = Math.max(0, Math.min(variantPage, totalPages - 1));

                if (totalPages > 1 && mouseButton == 0) {
                    if (inRect(mx, my, varPrevBtnX, 183, 10, 10)) {
                        variantPage = Math.max(0, variantPage - 1);
                        return true;
                    }
                    if (inRect(mx, my, varNextBtnX, 183, 10, 10)) {
                        variantPage = Math.min(totalPages - 1, variantPage + 1);
                        return true;
                    }
                }

                int startIdx = variantPage * pageSize;
                for (int i = 0; i < pageSize; i++) {
                    int vIdx = startIdx + i;
                    if (vIdx >= variants.size()) {
                        break;
                    }
                    if (inRect(mx, my, GRID_X + i * SLOT_SIZE, 195, SLOT_SIZE, SLOT_SIZE)) {
                        PreviewGuiTextures.showJeiFocus(variants.get(vIdx), mouseButton == 0);
                        return true;
                    }
                }
            }
        } else if (activeTab == TAB_UPGRADES) {
            List<UpgradeIngredient> upgrades = controller.getUpgrades();
            for (int r = 0; r < GRID_ROWS; r++) {
                for (int c = 0; c < GRID_COLS; c++) {
                    int sx = GRID_X + c * SLOT_SIZE;
                    int sy = GRID_Y + r * SLOT_SIZE;
                    if (!inRect(mx, my, sx, sy, SLOT_SIZE, SLOT_SIZE)) {
                        continue;
                    }
                    int idx = (upgradeScrollRow + r) * GRID_COLS + c;
                    if (idx < upgrades.size()) {
                        if (mouseButton == 0) {
                            controller.toggleUpgradeHighlight(idx);
                        } else if (mouseButton == 1) {
                            PreviewGuiTextures.showJeiFocus(upgrades.get(idx).descStack(), false);
                        }
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public boolean onMouseReleased(MousePos mousePos, RenderPos renderPos) {
        boolean handled = false;
        if (draggingYSlider) {
            draggingYSlider = false;
            controller.setLayerSliderDragging(false);
            handled = true;
        }
        if (draggingScrollbar) {
            draggingScrollbar = false;
            handled = true;
        }
        if (viewport.mouseReleased(mousePos.mouseX(), mousePos.mouseY())) {
            handled = true;
        }
        return handled;
    }

    @Override
    public boolean onMouseDWheel(MousePos mousePos, RenderPos renderPos, int wheel) {
        int mx = mousePos.mouseX();
        int my = mousePos.mouseY();
        if (viewport.mouseScrolled(mx, my, wheel)) {
            return true;
        }
        if (inRect(mx, my, SLIDER_COL_X, 21, SLIDER_COL_W, 132)) {
            controller.stepLayer(wheel > 0 ? 1 : -1);
            return true;
        }
        if (inRect(mx, my, CONTENT_X, CONTENT_Y, CONTENT_W, CONTENT_H)) {
            int delta = wheel > 0 ? -1 : 1;
            if (activeTab == TAB_MATERIALS) {
                int maxScroll = Math.max(0, (controller.getMaterials().size() + GRID_COLS - 1) / GRID_COLS - GRID_ROWS);
                materialScrollRow = Math.max(0, Math.min(maxScroll, materialScrollRow + delta));
                return true;
            } else if (activeTab == TAB_INSPECT) {
                PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
                if (sel != null && sel.getReplaceableVariants().size() > GRID_COLS) {
                    int totalPages = (sel.getReplaceableVariants().size() + GRID_COLS - 1) / GRID_COLS;
                    variantPage = Math.max(0, Math.min(totalPages - 1, variantPage + delta));
                    return true;
                }
            } else if (activeTab == TAB_UPGRADES) {
                int maxScroll = Math.max(0, (controller.getUpgrades().size() + GRID_COLS - 1) / GRID_COLS - GRID_ROWS);
                upgradeScrollRow = Math.max(0, Math.min(maxScroll, upgradeScrollRow + delta));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean onKeyTyped(char typedChar, int keyCode) {
        if (!hoveredJeiStack.isEmpty()) {
            return PreviewGuiTextures.handleJeiKeyTyped(hoveredJeiStack, keyCode);
        }
        return false;
    }

    private void handleActiveSliderDrags(int my) {
        if (draggingYSlider) {
            if (!Mouse.isButtonDown(0)) {
                draggingYSlider = false;
                controller.setLayerSliderDragging(false);
            } else {
                applyVerticalSliderFromY(my, true);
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

    private void applyVerticalSliderFromY(int my, boolean dragging) {
        float frac = 1.0f - (float) (my - SLIDER_TRACK_Y) / (float) Math.max(1, SLIDER_TRACK_H);
        frac = Math.max(0.0f, Math.min(1.0f, frac));
        int minY = controller.getMinPatternY();
        int maxY = controller.getMaxPatternY();
        int targetY = minY + Math.round(frac * (maxY - minY));
        controller.setCurrentLayerPatternY(targetY, dragging);
    }

    private void applyScrollbarFromY(int my) {
        float frac = (float) (my - SCROLL_Y) / (float) Math.max(1, SCROLL_H);
        frac = Math.max(0.0f, Math.min(1.0f, frac));
        if (activeTab == TAB_MATERIALS) {
            int maxScroll = Math.max(0, (controller.getMaterials().size() + GRID_COLS - 1) / GRID_COLS - GRID_ROWS);
            materialScrollRow = Math.round(frac * maxScroll);
        } else if (activeTab == TAB_UPGRADES) {
            int maxScroll = Math.max(0, (controller.getUpgrades().size() + GRID_COLS - 1) / GRID_COLS - GRID_ROWS);
            upgradeScrollRow = Math.round(frac * maxScroll);
        }
    }

    // ---- Tooltips ----

    @Override
    public List<String> getHoverTooltips(WidgetGui widgetGui, MousePos mousePos) {
        int mx = mousePos.mouseX();
        int my = mousePos.mouseY();
        Minecraft mc = Minecraft.getMinecraft();

        // Expand button
        if (inRect(mx, my, EXPAND_X, EXPAND_Y, EXPAND_W, EXPAND_H)) {
            return Collections.singletonList(I18n.format("gui.preview.button.fullscreen.tip"));
        }

        // Dimension badge & machine name -> full machine extra info
        if (inRect(mx, my, dimBadgeX, 4, dimBadgeW, 12) || inRect(mx, my, 22, 3, dimBadgeX - 22, 14)) {
            List<String> tips = new ArrayList<>();
            tips.add(TextFormatting.GOLD + machine.getLocalizedName());
            tips.addAll(controller.getMachineExtraInfoTooltip());
            return tips;
        }

        // Toolbar tooltips
        List<String> tbTip = getToolbarTooltip(mx, my);
        if (!tbTip.isEmpty()) {
            return tbTip;
        }

        // Y-Slider & Mode tooltips
        if (inRect(mx, my, SLIDER_COL_X, 21, SLIDER_COL_W, 132)) {
            PreviewViewMode mode = controller.getViewMode();
            return Arrays.asList(
                I18n.format("gui.preview.slider.mode", I18n.format(mode.getLangKey())),
                I18n.format("gui.preview.button.layer_render_scrollbar.state.tip",
                    controller.getCurrentLayerDisplayIndex(), controller.getTotalLayers()),
                TextFormatting.GRAY + I18n.format("gui.preview.slider.hint")
            );
        }

        // Bottom content item tooltips
        if (activeTab == TAB_MATERIALS) {
            List<MaterialAggregator.MaterialEntry> mats = controller.getMaterials();
            for (int r = 0; r < GRID_ROWS; r++) {
                for (int c = 0; c < GRID_COLS; c++) {
                    int sx = GRID_X + c * SLOT_SIZE;
                    int sy = GRID_Y + r * SLOT_SIZE;
                    if (!inRect(mx, my, sx, sy, SLOT_SIZE, SLOT_SIZE)) {
                        continue;
                    }
                    int idx = (materialScrollRow + r) * GRID_COLS + c;
                    if (idx < mats.size()) {
                        MaterialAggregator.MaterialEntry entry = mats.get(idx);
                        List<String> tips = getItemTooltip(mc, entry.getStack());
                        tips.add(TextFormatting.AQUA + I18n.format("gui.preview.material.count", entry.getCount()));
                        if (entry.isReplaceable()) {
                            tips.add(TextFormatting.YELLOW + I18n.format("gui.preview.material.replaceable", entry.getVariantCount()));
                        }
                        boolean active = controller.isMaterialEntryHighlighted(entry);
                        tips.add((active ? TextFormatting.GOLD : TextFormatting.GRAY)
                            + I18n.format(active ? "gui.preview.material.unhighlight.tip" : "gui.preview.material.highlight.tip"));
                        return tips;
                    }
                }
            }
        } else if (activeTab == TAB_INSPECT) {
            PreviewSceneController.SelectedBlockInfo sel = controller.getSelectedBlock();
            if (sel != null) {
                if (inRect(mx, my, 8, 174, SLOT_SIZE, SLOT_SIZE)) {
                    return getItemTooltip(mc, sel.getMainStack());
                }
                List<ItemStack> variants = sel.getReplaceableVariants();
                int pageSize = GRID_COLS;
                int totalPages = Math.max(1, (variants.size() + pageSize - 1) / pageSize);
                int page = Math.max(0, Math.min(variantPage, totalPages - 1));
                int startIdx = page * pageSize;
                for (int i = 0; i < pageSize; i++) {
                    int vIdx = startIdx + i;
                    if (vIdx >= variants.size()) {
                        break;
                    }
                    if (inRect(mx, my, GRID_X + i * SLOT_SIZE, 195, SLOT_SIZE, SLOT_SIZE)) {
                        List<String> tips = getItemTooltip(mc, variants.get(vIdx));
                        tips.add(TextFormatting.GRAY + I18n.format("gui.preview.inspect.variant.tip"));
                        return tips;
                    }
                }
            }
        } else if (activeTab == TAB_UPGRADES) {
            List<UpgradeIngredient> upgrades = controller.getUpgrades();
            for (int r = 0; r < GRID_ROWS; r++) {
                for (int c = 0; c < GRID_COLS; c++) {
                    int sx = GRID_X + c * SLOT_SIZE;
                    int sy = GRID_Y + r * SLOT_SIZE;
                    if (!inRect(mx, my, sx, sy, SLOT_SIZE, SLOT_SIZE)) {
                        continue;
                    }
                    int idx = (upgradeScrollRow + r) * GRID_COLS + c;
                    if (idx < upgrades.size()) {
                        UpgradeIngredient upg = upgrades.get(idx);
                        List<String> tips = new ArrayList<>(upg.replacement().getDescriptionLines());
                        tips.add(I18n.format(controller.isUpgradeHighlighted(idx)
                            ? "gui.preview.button.toggle_upgrade_display.item.disable_overlay.tip"
                            : "gui.preview.button.toggle_upgrade_display.item.enable_overlay.tip"));
                        return tips;
                    }
                }
            }
        }

        return Collections.emptyList();
    }

    private List<String> getToolbarTooltip(int mx, int my) {
        if (mx < TB_X || mx >= TB_X + TB_BTN_SIZE) {
            return Collections.emptyList();
        }
        int y = 22;
        if (my >= y && my < y + TB_BTN_SIZE) {
            return Collections.singletonList(I18n.format("gui.preview.button.reset_center.tip"));
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            return Collections.singletonList(I18n.format(controller.isHighlightController()
                ? "gui.preview.button.toggle_controller_highlight.disable.tip"
                : "gui.preview.button.toggle_controller_highlight.enable.tip"));
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            return Collections.singletonList(I18n.format(controller.isStructureFormed()
                ? "gui.preview.button.toggle_unformed.tip"
                : "gui.preview.button.toggle_formed.tip"));
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            return controller.isCycleBlocks()
                ? Collections.singletonList(I18n.format("gui.preview.button.disable_cycle_replaceable_blocks.tip"))
                : Arrays.asList(
                    I18n.format("gui.preview.button.enable_cycle_replaceable_blocks.tip.0"),
                    I18n.format("gui.preview.button.enable_cycle_replaceable_blocks.tip.1"));
        }
        y += TB_BTN_SIZE + TB_GAP;
        if (my >= y && my < y + TB_BTN_SIZE) {
            return Collections.singletonList(I18n.format("gui.preview.button.place_world_preview.tip"));
        }
        if (controller.hasDynamicPatterns()) {
            if (my >= 121 && my < 135) {
                return Collections.singletonList(I18n.format("gui.preview.button.dynamic_pattern_plus.tip", controller.getDynamicPatternSize()));
            }
            if (my >= 137 && my < 151) {
                return Collections.singletonList(I18n.format("gui.preview.button.dynamic_pattern_subtract.tip", controller.getDynamicPatternSize()));
            }
        }
        return Collections.emptyList();
    }

    private static List<String> getItemTooltip(Minecraft mc, ItemStack stack) {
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
