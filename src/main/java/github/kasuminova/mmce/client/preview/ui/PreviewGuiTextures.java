package github.kasuminova.mmce.client.preview.ui;

import github.kasuminova.mmce.client.preview.state.PreviewCamera;
import hellfirepvp.modularmachinery.ModularMachinery;
import hellfirepvp.modularmachinery.client.ClientProxy;
import hellfirepvp.modularmachinery.common.base.Mods;
import hellfirepvp.modularmachinery.common.integration.ModIntegrationJEI;
import mezz.jei.api.recipe.IFocus;
import mezz.jei.config.KeyBindings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.Optional;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nonnull;
import java.util.Locale;

/**
 * Native Minecraft 1.12.2 pixel-art UI drawing primitives, icon atlas helpers,
 * compact large-number formatting, XYZ orientation gizmo, and JEI keybind helpers.
 */
public final class PreviewGuiTextures {
    public static final ResourceLocation ICONS_TEXTURE =
        new ResourceLocation(ModularMachinery.MODID, "textures/gui/preview_icons.png");
    public static final int ICON_ATLAS_W = 128;
    public static final int ICON_ATLAS_H = 64;

    // Classic 1.12.2 MC GUI palette
    public static final int PANEL_BG             = 0xFFC6C6C6;
    public static final int PANEL_SUB_BG         = 0xFFB0B0B0;
    public static final int PANEL_HI             = 0xFFFFFFFF;
    public static final int PANEL_SH             = 0xFF555555;
    public static final int PANEL_OUTER          = 0xFF1A1A1A;

    public static final int HEADER_BG            = 0xFF525864;
    public static final int HEADER_HI            = 0xFF727A8A;
    public static final int HEADER_SH            = 0xFF2D313A;

    public static final int SLOT_BG              = 0xFF8B8B8B;
    public static final int SLOT_DARK            = 0xFF373737;
    public static final int SLOT_LIGHT           = 0xFFFFFFFF;
    public static final int SLOT_HOVER           = 0x60FFFFFF;
    public static final int SLOT_HIGHLIGHT_GREEN = 0xFF55FF55;
    public static final int SLOT_HIGHLIGHT_GOLD  = 0xFFFFC828;
    public static final int SLOT_HIGHLIGHT_CYAN  = 0xFF38E0F5;

    public static final int VIEWPORT_BG          = 0xFF1A212C;
    public static final int PROGRESS_TRACK       = 0xFF162734;
    public static final int PROGRESS_CYAN        = 0xFF2CC8DE;
    public static final int PROGRESS_CYAN_HI     = 0xFF6FEAF8;

    public static final int BTN_BG               = 0xFFC2C2C2;
    public static final int BTN_HOVER            = 0xFFD4DCE8;
    public static final int BTN_ACTIVE           = 0xFFA4B8C4;
    public static final int BTN_DISABLED         = 0xFFA0A0A0;

    public static final int BTN_BLUE_BG          = 0xFF5383BF;
    public static final int BTN_BLUE_HOVER       = 0xFF689AD8;
    public static final int BTN_BLUE_HI          = 0xFF88BAF0;
    public static final int BTN_BLUE_SH          = 0xFF2C4D78;

    public static final int TEXT_DARK            = 0xFF3F3F3F;
    public static final int TEXT_MUTED           = 0xFF6C6C6C;
    public static final int TEXT_WHITE           = 0xFFF2F2F2;
    public static final int TEXT_GOLD            = 0xFFFFDF59;
    public static final int TEXT_CYAN            = 0xFF45E0F5;
    public static final int TEXT_YELLOW_COUNT    = 0xFFFFEA70;

    // Icon atlas coordinates (slotX, slotY in 16x16 grid)
    public static final int ICON_RESET_X         = 0, ICON_RESET_Y         = 0;
    public static final int ICON_TARGET_OFF_X    = 1, ICON_TARGET_OFF_Y    = 0;
    public static final int ICON_TARGET_ON_X     = 2, ICON_TARGET_ON_Y     = 0;
    public static final int ICON_FORMED_OFF_X    = 3, ICON_FORMED_OFF_Y    = 0;
    public static final int ICON_FORMED_ON_X     = 4, ICON_FORMED_ON_Y     = 0;
    public static final int ICON_CYCLE_OFF_X     = 5, ICON_CYCLE_OFF_Y     = 0;
    public static final int ICON_CYCLE_ON_X      = 6, ICON_CYCLE_ON_Y      = 0;
    public static final int ICON_PROJECT_X       = 7, ICON_PROJECT_Y       = 0;

    public static final int ICON_EXPAND_X        = 0, ICON_EXPAND_Y        = 1;
    public static final int ICON_CLOSE_X         = 1, ICON_CLOSE_Y         = 1;
    public static final int ICON_PLUS_X          = 2, ICON_PLUS_Y          = 1;
    public static final int ICON_MINUS_X         = 3, ICON_MINUS_Y         = 1;
    public static final int ICON_MODE_3D_X       = 4, ICON_MODE_3D_Y       = 1;
    public static final int ICON_MODE_BUILDUP_X  = 5, ICON_MODE_BUILDUP_Y  = 1;
    public static final int ICON_MODE_SLICE_X    = 6, ICON_MODE_SLICE_Y    = 1;
    public static final int ICON_INFO_X          = 7, ICON_INFO_Y          = 1;

    private PreviewGuiTextures() {
    }

    public static void drawMcPanel(int x, int y, int w, int h) {
        drawBeveledBox(x, y, w, h, PANEL_BG, PANEL_HI, PANEL_SH, PANEL_OUTER);
    }

    public static void drawMcSubPanel(int x, int y, int w, int h) {
        // Outer dark border + slightly darker recessed-look MC section card
        Gui.drawRect(x, y, x + w, y + h, PANEL_SH);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, PANEL_SUB_BG);
        Gui.drawRect(x + 1, y + 1, x + w - 2, y + 2, 0xFFD8D8D8);
        Gui.drawRect(x + 1, y + 1, x + 2, y + h - 2, 0xFFD8D8D8);
        Gui.drawRect(x + 2, y + h - 2, x + w - 1, y + h - 1, 0xFF7A7A7A);
        Gui.drawRect(x + w - 2, y + 2, x + w - 1, y + h - 1, 0xFF7A7A7A);
    }

    public static void drawBeveledBox(int x, int y, int w, int h, int fill, int hi, int sh, int outer) {
        if (w <= 2 || h <= 2) {
            return;
        }
        Gui.drawRect(x, y, x + w, y + h, outer);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, fill);
        // Top & left highlight
        Gui.drawRect(x + 1, y + 1, x + w - 2, y + 2, hi);
        Gui.drawRect(x + 1, y + 1, x + 2, y + h - 2, hi);
        // Bottom & right shadow
        Gui.drawRect(x + 2, y + h - 2, x + w - 1, y + h - 1, sh);
        Gui.drawRect(x + w - 2, y + 2, x + w - 1, y + h - 1, sh);
    }

    public static void drawRecessedBox(int x, int y, int w, int h, int fill) {
        if (w <= 2 || h <= 2) {
            return;
        }
        Gui.drawRect(x, y, x + w, y + h, SLOT_LIGHT);
        Gui.drawRect(x, y, x + w - 1, y + h - 1, SLOT_DARK);
        Gui.drawRect(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    public static void drawSlot(int x, int y, int size, boolean hovered, int activeBorderColor) {
        drawRecessedBox(x, y, size, size, SLOT_BG);
        if (activeBorderColor != 0) {
            // Crisp 1px inner glowing frame
            Gui.drawRect(x + 1, y + 1, x + size - 1, y + 2, activeBorderColor);
            Gui.drawRect(x + 1, y + size - 2, x + size - 1, y + size - 1, activeBorderColor);
            Gui.drawRect(x + 1, y + 1, x + 2, y + size - 1, activeBorderColor);
            Gui.drawRect(x + size - 2, y + 1, x + size - 1, y + size - 1, activeBorderColor);
        }
        if (hovered) {
            Gui.drawRect(x + 1, y + 1, x + size - 1, y + size - 1, SLOT_HOVER);
        }
    }

    public static void drawMcButton(int x, int y, int w, int h, boolean hovered, boolean active, boolean blueTint, boolean disabled) {
        int fill;
        int hi;
        int sh;
        if (disabled) {
            fill = BTN_DISABLED;
            hi = 0xFFB8B8B8;
            sh = 0xFF6E6E6E;
        } else if (blueTint) {
            fill = hovered ? BTN_BLUE_HOVER : BTN_BLUE_BG;
            hi = active ? BTN_BLUE_SH : BTN_BLUE_HI;
            sh = active ? BTN_BLUE_HI : BTN_BLUE_SH;
        } else if (active) {
            fill = hovered ? 0xFFB5C7D4 : BTN_ACTIVE;
            hi = PANEL_SH;
            sh = PANEL_HI;
        } else {
            fill = hovered ? BTN_HOVER : BTN_BG;
            hi = PANEL_HI;
            sh = PANEL_SH;
        }
        drawBeveledBox(x, y, w, h, fill, hi, sh, PANEL_OUTER);
    }

    public static void drawMcTab(int x, int y, int w, int h, String label,
                                 boolean active, boolean hovered, boolean disabled, boolean showDot,
                                 FontRenderer fontRenderer) {
        int topY = active ? y : y + 1;
        int tabH = active ? h + 1 : h - 1;
        int bg = active ? PANEL_BG : (hovered && !disabled ? 0xFFB8B8B8 : 0xFFA4A4A4);
        int hi = active ? PANEL_HI : 0xFFC0C0C0;
        int sh = active ? PANEL_SH : 0xFF606060;

        // Top & side black frame
        Gui.drawRect(x + 1, topY, x + w - 1, topY + 1, PANEL_OUTER);
        Gui.drawRect(x, topY + 1, x + 1, topY + tabH, PANEL_OUTER);
        Gui.drawRect(x + w - 1, topY + 1, x + w, topY + tabH, PANEL_OUTER);
        if (!active) {
            Gui.drawRect(x, topY + tabH - 1, x + w, topY + tabH, PANEL_OUTER);
        }

        // Fill & bevel
        Gui.drawRect(x + 1, topY + 1, x + w - 1, topY + tabH + (active ? 1 : -1), bg);
        Gui.drawRect(x + 1, topY + 1, x + w - 2, topY + 2, hi);
        Gui.drawRect(x + 1, topY + 1, x + 2, topY + tabH - 1, hi);
        Gui.drawRect(x + w - 2, topY + 2, x + w - 1, topY + tabH - 1, sh);

        int textColor = disabled ? 0xFF7B7B7B : (active ? 0xFF202020 : TEXT_DARK);
        float scale = 0.78f;
        int textW = Math.round(fontRenderer.getStringWidth(label) * scale);
        int tx = x + (w - textW) / 2;
        int ty = topY + (tabH - Math.round(fontRenderer.FONT_HEIGHT * scale)) / 2 + 1;
        drawScaledString(fontRenderer, label, tx, ty, scale, textColor, false);

        if (showDot && !disabled) {
            Gui.drawRect(x + w - 5, topY + 3, x + w - 3, topY + 5, SLOT_HIGHLIGHT_CYAN);
        }
    }

    public static void drawIcon(int slotX, int slotY, int x, int y, int drawSize) {
        Minecraft.getMinecraft().getTextureManager().bindTexture(ICONS_TEXTURE);
        GlStateManager.enableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);

        float u0 = (slotX * 16.0f) / ICON_ATLAS_W;
        float v0 = (slotY * 16.0f) / ICON_ATLAS_H;
        float u1 = ((slotX + 1) * 16.0f) / ICON_ATLAS_W;
        float v1 = ((slotY + 1) * 16.0f) / ICON_ATLAS_H;

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
        buf.pos(x, y + drawSize, 0.0D).tex(u0, v1).endVertex();
        buf.pos(x + drawSize, y + drawSize, 0.0D).tex(u1, v1).endVertex();
        buf.pos(x + drawSize, y, 0.0D).tex(u1, v0).endVertex();
        buf.pos(x, y, 0.0D).tex(u0, v0).endVertex();
        tess.draw();
    }

    public static void drawItemInSlot(Minecraft mc, @Nonnull ItemStack stack, int slotX, int slotY, int slotSize, int displayCount) {
        if (stack.isEmpty()) {
            return;
        }
        int itemX = slotX + (slotSize - 16) / 2;
        int itemY = slotY + (slotSize - 16) / 2;

        GlStateManager.pushMatrix();
        RenderHelper.enableGUIStandardItemLighting();
        GlStateManager.enableDepth();
        mc.getRenderItem().zLevel = 100.0F;
        mc.getRenderItem().renderItemAndEffectIntoGUI(stack, itemX, itemY);
        mc.getRenderItem().zLevel = 0.0F;
        RenderHelper.disableStandardItemLighting();
        GlStateManager.disableDepth();
        GlStateManager.popMatrix();

        if (displayCount > 1) {
            String formatted = formatCompactCount(displayCount);
            float scale = formatted.length() >= 4 ? 0.62f : 0.72f;
            int strW = Math.round(mc.fontRenderer.getStringWidth(formatted) * scale);
            int tx = slotX + slotSize - 2 - strW;
            int ty = slotY + slotSize - 2 - Math.round(mc.fontRenderer.FONT_HEIGHT * scale);
            GlStateManager.pushMatrix();
            GlStateManager.translate(0.0F, 0.0F, 260.0F);
            drawScaledString(mc.fontRenderer, formatted, tx, ty, scale,
                displayCount >= 1000 ? TEXT_YELLOW_COUNT : TEXT_WHITE, true);
            GlStateManager.popMatrix();
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    @Nonnull
    public static String formatCompactCount(int count) {
        if (count < 1000) {
            return Integer.toString(count);
        }
        if (count < 10_000) {
            double k = count / 1000.0;
            return (count % 1000 == 0) ? (count / 1000) + "k" : String.format(Locale.ROOT, "%.1fk", k);
        }
        if (count < 100_000) {
            double k = count / 1000.0;
            return (count % 1000 < 100) ? (count / 1000) + "k" : String.format(Locale.ROOT, "%.1fk", k);
        }
        if (count < 1_000_000) {
            return (count / 1000) + "k";
        }
        double m = count / 1_000_000.0;
        return String.format(Locale.ROOT, "%.1fM", m);
    }

    public static void drawScaledString(FontRenderer font, String text, float x, float y, float scale, int color, boolean shadow) {
        if (text == null || text.isEmpty()) {
            return;
        }
        GlStateManager.pushMatrix();
        GlStateManager.translate(x, y, 0.0F);
        GlStateManager.scale(scale, scale, 1.0F);
        font.drawString(text, 0.0F, 0.0F, color, shadow);
        GlStateManager.popMatrix();
    }

    @Nonnull
    public static String trimWithEllipsis(FontRenderer font, String text, int maxWidth) {
        if (text == null || text.isEmpty() || maxWidth <= 8) {
            return "";
        }
        if (font.getStringWidth(text) <= maxWidth) {
            return text;
        }
        int ellW = font.getStringWidth("...");
        String trimmed = font.trimStringToWidth(text, Math.max(0, maxWidth - ellW));
        return trimmed + "...";
    }

    /**
     * Draws a crisp RGB XYZ orientation triad rotated by the preview camera in the viewport corner.
     */
    public static void drawXyzGizmo(int centerX, int centerY, float axisLen, @Nonnull PreviewCamera camera, FontRenderer font) {
        // Project world unit axes (1,0,0), (0,1,0), (0,0,1) onto camera screen basis (right, up)
        float rx = camera.getRightX(), ry = camera.getRightY(), rz = camera.getRightZ();
        float ux = camera.getUpX(),    uy = camera.getUpY(),    uz = camera.getUpZ();
        float fx = camera.getForwardX(), fy = camera.getForwardY(), fz = camera.getForwardZ();

        // Screen X = dot(axis, right), Screen Y = -dot(axis, up), Depth = dot(axis, forward)
        float[][] axes = new float[][]{
            {rx, -ux, fx, 0.95f, 0.28f, 0.28f}, // X (Red)
            {ry, -uy, fy, 0.30f, 0.92f, 0.36f}, // Y (Green)
            {rz, -uz, fz, 0.30f, 0.62f, 1.00f}  // Z (Blue)
        };
        String[] labels = {"X", "Y", "Z"};
        int[] labelColors = {0xFFFF5555, 0xFF55FF55, 0xFF55AAFF};

        // Painter's sort back-to-front by forward depth
        Integer[] order = {0, 1, 2};
        java.util.Arrays.sort(order, (a, b) -> Float.compare(axes[b][2], axes[a][2]));

        GlStateManager.disableTexture2D();
        GlStateManager.enableBlend();
        GlStateManager.disableDepth();
        GlStateManager.glLineWidth(1.8F);

        Tessellator tess = Tessellator.getInstance();
        BufferBuilder buf = tess.getBuffer();
        buf.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
        for (int idx : order) {
            float[] a = axes[idx];
            float ex = centerX + a[0] * axisLen;
            float ey = centerY + a[1] * axisLen;
            buf.pos(centerX, centerY, 0.0D).color(a[3], a[4], a[5], 0.95f).endVertex();
            buf.pos(ex, ey, 0.0D).color(a[3], a[4], a[5], 0.95f).endVertex();
        }
        tess.draw();
        GlStateManager.glLineWidth(1.0F);
        GlStateManager.enableTexture2D();

        // Draw crisp axis labels slightly past the tips
        float labelScale = 0.68f;
        for (int idx : order) {
            float[] a = axes[idx];
            float lx = centerX + a[0] * (axisLen + 4.5f) - 2.0f;
            float ly = centerY + a[1] * (axisLen + 4.5f) - 2.5f;
            drawScaledString(font, labels[idx], lx, ly, labelScale, labelColors[idx], true);
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * Handles JEI Show Recipe (R), Show Uses (U), and Bookmark (A) keys for a hovered ItemStack.
     */
    public static boolean handleJeiKeyTyped(@Nonnull ItemStack stack, int keyCode) {
        if (stack.isEmpty() || !Mods.JEI.isPresent()) {
            return false;
        }
        return handleJeiKeyTypedInternal(stack, keyCode);
    }

    public static boolean showJeiFocus(@Nonnull ItemStack stack, boolean recipeOutputMode) {
        if (stack.isEmpty() || !Mods.JEI.isPresent()) {
            return false;
        }
        return showJeiFocusInternal(stack, recipeOutputMode);
    }

    @Optional.Method(modid = "jei")
    private static boolean handleJeiKeyTypedInternal(ItemStack stack, int keyCode) {
        int showRecipeKey = KeyBindings.showRecipe.getKeyCode();
        int showUsesKey = KeyBindings.showUses.getKeyCode();
        int bookmarkKey = KeyBindings.bookmark.getKeyCode();

        if (showRecipeKey > 0 && showRecipeKey <= 255 && showRecipeKey == keyCode) {
            return showJeiFocusInternal(stack, true);
        }
        if (showUsesKey > 0 && showUsesKey <= 255 && showUsesKey == keyCode) {
            return showJeiFocusInternal(stack, false);
        }
        if (bookmarkKey > 0 && bookmarkKey <= 255 && bookmarkKey == keyCode) {
            ModIntegrationJEI.addItemStackToBookmarkList(stack.copy());
            return true;
        }
        return false;
    }

    @Optional.Method(modid = "jei")
    private static boolean showJeiFocusInternal(ItemStack stack, boolean recipeOutputMode) {
        if (ModIntegrationJEI.recipeRegistry == null || ModIntegrationJEI.jeiRuntime == null) {
            return false;
        }
        ItemStack copy = stack.copy();
        copy.setCount(1);
        IFocus.Mode mode = recipeOutputMode ? IFocus.Mode.OUTPUT : IFocus.Mode.INPUT;
        ClientProxy.clientScheduler.addRunnable(() -> {
            IFocus<ItemStack> focus = ModIntegrationJEI.recipeRegistry.createFocus(mode, copy);
            ModIntegrationJEI.jeiRuntime.getRecipesGui().show(focus);
        }, 0);
        return true;
    }
}
