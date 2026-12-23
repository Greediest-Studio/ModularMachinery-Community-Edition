package github.kasuminova.mmce.client.preview.ui;

import github.kasuminova.mmce.client.preview.state.PreviewSceneController;
import github.kasuminova.mmce.client.preview.state.PreviewViewMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Mouse;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.function.Consumer;

/**
 * Reusable 3D blueprint viewport component shared by both the compact JEI panel
 * and the fullscreen Blueprint Inspector.
 * <p>
 * Handles LMB orbit, RMB distance-scaled pan, proportional wheel zoom,
 * click-to-pick via pure CPU 3D-DDA raycasting, XYZ orientation gizmo, and status/progress overlay.
 */
public final class PreviewViewportWidget {
    private static final int  CLICK_DRAG_TOLERANCE_PX = 5;
    private static final long STALE_RELEASE_TIMEOUT_MS = 350L;

    private final PreviewSceneController controller;
    private final boolean                fullscreenOverlay;

    private int x, y, width, height;

    private boolean pressPending    = false;
    private boolean dragStarted     = false;
    private int     dragButton      = -1;
    private int     pressMouseX     = 0;
    private int     pressMouseY     = 0;
    private int     pressRawMouseX  = 0;
    private int     pressRawMouseY  = 0;
    private int     lastRawMouseX   = 0;
    private int     lastRawMouseY   = 0;
    private long    buttonUpSeenMs  = 0L;

    @Nullable
    private Consumer<PreviewSceneController.SelectedBlockInfo> onBlockPicked;

    public PreviewViewportWidget(@Nonnull PreviewSceneController controller, boolean fullscreenOverlay) {
        this.controller = controller;
        this.fullscreenOverlay = fullscreenOverlay;
    }

    public void setBounds(int x, int y, int width, int height) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
    }

    public void setOnBlockPicked(@Nullable Consumer<PreviewSceneController.SelectedBlockInfo> listener) {
        this.onBlockPicked = listener;
    }

    public boolean isMouseOver(int mouseX, int mouseY) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    /**
     * Renders the recessed viewport frame, 3D scene, XYZ gizmo, and optional top/bottom overlays.
     *
     * @param absGuiX absolute GUI-space X (including JEI recipe translation offset) for FBO/scissor positioning
     * @param absGuiY absolute GUI-space Y (including JEI recipe translation offset)
     * @param drawX   local draw X in the current GL matrix space
     * @param drawY   local draw Y in the current GL matrix space
     */
    public void render(int absGuiX, int absGuiY, int drawX, int drawY, FontRenderer font) {
        pollHighFrequencyDrag();

        // Recessed MC border around viewport
        PreviewGuiTextures.drawRecessedBox(drawX, drawY, width, height, PreviewGuiTextures.VIEWPORT_BG);

        int innerDrawX = drawX + 1;
        int innerDrawY = drawY + 1;
        int innerAbsX = absGuiX + 1;
        int innerAbsY = absGuiY + 1;
        int innerW = Math.max(1, width - 2);
        int innerH = Math.max(1, height - 2);

        // Render 3D scene (FBO-cached when idle; FBO blits at local draw coords, direct fallback uses abs coords)
        controller.renderViewport(innerAbsX, innerAbsY, innerDrawX, innerDrawY, innerW, innerH);

        // XYZ orientation triad in bottom-left corner
        int gizmoRadius = fullscreenOverlay ? 15 : 10;
        int gizmoX = innerDrawX + gizmoRadius + (fullscreenOverlay ? 10 : 6);
        int gizmoY = innerDrawY + innerH - gizmoRadius - (fullscreenOverlay ? 10 : 6);
        PreviewGuiTextures.drawXyzGizmo(gizmoX, gizmoY, gizmoRadius, controller.getCamera(), font);

        // Top progress / layer status overlay
        renderTopStatusOverlay(innerDrawX, innerDrawY, innerW, font);

        // Fullscreen bottom mouse hint pill
        if (fullscreenOverlay && innerW >= 200) {
            renderBottomControlsHint(innerDrawX, innerDrawY, innerW, innerH, font);
        }
    }

    private void renderTopStatusOverlay(int innerX, int innerY, int innerW, FontRenderer font) {
        boolean busy = controller.isBusyCompiling();
        PreviewViewMode mode = controller.getViewMode();

        if (fullscreenOverlay) {
            String statusText = null;
            float barProgress = -1.0f;
            if (busy) {
                float p = controller.getOverallProgress();
                statusText = I18n.format("gui.preview.compiling.progress", Math.round(p * 100.0f));
                barProgress = p;
            } else if (mode == PreviewViewMode.BUILD_UP) {
                int cur = controller.getCurrentLayerDisplayIndex();
                int total = controller.getTotalLayers();
                int pct = Math.round((cur * 100.0f) / Math.max(1, total));
                statusText = I18n.format("gui.preview.overlay.build_up", cur, total, pct);
                barProgress = (float) cur / Math.max(1, total);
            } else if (mode == PreviewViewMode.SINGLE_SLICE) {
                int cur = controller.getCurrentLayerDisplayIndex();
                int total = controller.getTotalLayers();
                statusText = I18n.format("gui.preview.overlay.slice", cur, total);
                barProgress = (float) cur / Math.max(1, total);
            } else if (controller.getEngine().isVramBudgetExceeded()) {
                statusText = I18n.format("gui.preview.warn.vram_budget");
            } else if (controller.getEngine().getTesrTruncatedCount() > 0) {
                statusText = I18n.format("gui.preview.warn.tesr_limit", controller.getEngine().getTesrTruncatedCount());
            }

            if (statusText != null) {
                int tw = font.getStringWidth(statusText);
                int tx = innerX + (innerW - tw) / 2;
                font.drawStringWithShadow(statusText, tx, innerY + 5, PreviewGuiTextures.TEXT_WHITE);
            }
            if (barProgress >= 0.0f) {
                int barX = innerX + 8;
                int barY = innerY + 17;
                int barW = Math.max(10, innerW - 16);
                Gui.drawRect(barX, barY, barX + barW, barY + 4, 0xCC0D1822);
                Gui.drawRect(barX, barY, barX + barW, barY + 1, 0xFF28485A);
                int fillW = Math.round((barW - 2) * Math.min(1.0f, Math.max(0.0f, barProgress)));
                if (fillW > 0) {
                    Gui.drawRect(barX + 1, barY + 1, barX + 1 + fillW, barY + 3, PreviewGuiTextures.PROGRESS_CYAN);
                }
            }
        } else {
            // Compact JEI mode: unobtrusive 2px cyan bar only while compiling or tiny warning badge
            if (busy) {
                float p = controller.getOverallProgress();
                Gui.drawRect(innerX, innerY, innerX + innerW, innerY + 2, PreviewGuiTextures.PROGRESS_TRACK);
                int fillW = Math.round(innerW * Math.min(1.0f, Math.max(0.05f, p)));
                Gui.drawRect(innerX, innerY, innerX + fillW, innerY + 2, PreviewGuiTextures.PROGRESS_CYAN);
            } else if (controller.getEngine().isVramBudgetExceeded() || controller.getEngine().getTesrTruncatedCount() > 0) {
                String warn = controller.getEngine().isVramBudgetExceeded()
                    ? I18n.format("gui.preview.warn.vram_short")
                    : I18n.format("gui.preview.warn.tesr_short");
                PreviewGuiTextures.drawScaledString(font, warn, innerX + 3, innerY + 3, 0.65f, 0xFFFFCC55, true);
            }
        }
    }

    private void renderBottomControlsHint(int innerX, int innerY, int innerW, int innerH, FontRenderer font) {
        String hint = I18n.format("gui.preview.controls.hint");
        float scale = 0.85f;
        int tw = Math.round(font.getStringWidth(hint) * scale);
        int pillW = Math.min(innerW - 16, tw + 12);
        int pillH = 13;
        int px = innerX + (innerW - pillW) / 2;
        int py = innerY + innerH - pillH - 5;
        Gui.drawRect(px, py, px + pillW, py + pillH, 0xAA0C1118);
        Gui.drawRect(px, py, px + pillW, py + 1, 0x55394A5E);
        Gui.drawRect(px, py + pillH - 1, px + pillW, py + pillH, 0x55394A5E);
        PreviewGuiTextures.drawScaledString(
            font,
            PreviewGuiTextures.trimWithEllipsis(font, hint, Math.round((pillW - 8) / scale)),
            px + (pillW - Math.min(tw, pillW - 8)) / 2.0f,
            py + 3.0f,
            scale,
            0xFFDCE4EE,
            true
        );
    }

    public boolean mouseClicked(int mouseX, int mouseY, int mouseButton) {
        if (!isMouseOver(mouseX, mouseY)) {
            return false;
        }
        if (mouseButton == 0 || mouseButton == 1) {
            pressPending = true;
            dragStarted = false;
            dragButton = mouseButton;
            pressMouseX = mouseX;
            pressMouseY = mouseY;
            pressRawMouseX = Mouse.getX();
            pressRawMouseY = Mouse.getY();
            lastRawMouseX = pressRawMouseX;
            lastRawMouseY = pressRawMouseY;
            buttonUpSeenMs = 0L;
            return true;
        }
        return false;
    }

    public boolean mouseReleased(int mouseX, int mouseY) {
        if (!pressPending) {
            return false;
        }
        int btn = dragButton;
        boolean wasDrag = dragStarted;
        pressPending = false;
        dragStarted = false;
        dragButton = -1;
        buttonUpSeenMs = 0L;

        // Left-click without dragging -> pure CPU 3D-DDA block pick!
        if (btn == 0
            && !wasDrag
            && Math.abs(mouseX - pressMouseX) <= CLICK_DRAG_TOLERANCE_PX
            && Math.abs(mouseY - pressMouseY) <= CLICK_DRAG_TOLERANCE_PX
            && isMouseOver(mouseX, mouseY)) {
            double localX = mouseX - (x + 1);
            double localY = mouseY - (y + 1);
            int innerW = Math.max(1, width - 2);
            int innerH = Math.max(1, height - 2);
            PreviewSceneController.SelectedBlockInfo picked = controller.pickBlockAt(localX, localY, innerW, innerH);
            if (onBlockPicked != null) {
                onBlockPicked.accept(picked);
            }
        }
        return true;
    }

    public boolean mouseScrolled(int mouseX, int mouseY, int wheelDelta) {
        if (!isMouseOver(mouseX, mouseY) || wheelDelta == 0) {
            return false;
        }
        controller.getCamera().zoomByWheel(wheelDelta);
        controller.getEngine().markDirty();
        return true;
    }

    public boolean isDragging() {
        return pressPending && dragStarted;
    }

    public void cancelDrag() {
        pressPending = false;
        dragStarted = false;
        dragButton = -1;
        buttonUpSeenMs = 0L;
    }

    private void pollHighFrequencyDrag() {
        if (!pressPending) {
            return;
        }
        // NOTE: GuiScreen.handleInput() only delivers mouseReleased at 20 TPS (every 50ms),
        // while render() runs at 60-300 FPS. Never discard a non-drag click before mouseReleased arrives!
        if (!Mouse.isButtonDown(dragButton)) {
            if (dragStarted) {
                pressPending = false;
                dragStarted = false;
                dragButton = -1;
                buttonUpSeenMs = 0L;
            } else {
                long now = System.currentTimeMillis();
                if (buttonUpSeenMs == 0L) {
                    buttonUpSeenMs = now;
                } else if (now - buttonUpSeenMs > STALE_RELEASE_TIMEOUT_MS) {
                    pressPending = false;
                    dragButton = -1;
                    buttonUpSeenMs = 0L;
                }
            }
            return;
        }
        buttonUpSeenMs = 0L;

        int rawX = Mouse.getX();
        int rawY = Mouse.getY();
        Minecraft mc = Minecraft.getMinecraft();
        int scale = Math.max(1, new ScaledResolution(mc).getScaleFactor());

        if (!dragStarted) {
            float totalDxGui = Math.abs(rawX - pressRawMouseX) / (float) scale;
            float totalDyGui = Math.abs(rawY - pressRawMouseY) / (float) scale;
            if (totalDxGui <= CLICK_DRAG_TOLERANCE_PX && totalDyGui <= CLICK_DRAG_TOLERANCE_PX) {
                return;
            }
            dragStarted = true;
            lastRawMouseX = rawX;
            lastRawMouseY = rawY;
            return;
        }

        int dxRaw = rawX - lastRawMouseX;
        int dyRaw = rawY - lastRawMouseY;
        if (dxRaw == 0 && dyRaw == 0) {
            return;
        }
        lastRawMouseX = rawX;
        lastRawMouseY = rawY;

        float dxGui = dxRaw / (float) scale;
        // LWJGL raw mouse Y grows upward; GUI Y grows downward -> negate
        float dyGui = -dyRaw / (float) scale;

        if (dragButton == 0) {
            controller.getCamera().orbitByPixels(dxGui, dyGui);
            controller.getEngine().markDirty();
        } else if (dragButton == 1) {
            controller.getCamera().panByPixels(dxGui, dyGui, Math.max(1, height - 2));
            controller.getEngine().markDirty();
        }
    }

    public int getX() { return x; }
    public int getY() { return y; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
}
