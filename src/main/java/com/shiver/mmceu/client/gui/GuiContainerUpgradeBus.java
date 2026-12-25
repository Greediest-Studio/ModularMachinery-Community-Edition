package com.shiver.mmceu.client.gui;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Restored original MMCE Upgrade Bus GUI using textures/gui/guiupgradebus.png with dynamic slot frames and scrolling. */
public final class GuiContainerUpgradeBus extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation TEXTURES_UPGRADE_BUS = new ResourceLocation("mmceu", "textures/gui/guiupgradebus.png");
    private static final float FONT_SCALE = 0.72F;
    private static final int SLOT_START_X = 8;
    private static final int SLOT_START_Y = 17;
    private static final int MAX_DESC_LINES = 15;

    private int descScroll;
    private int maxDescScroll;

    public GuiContainerUpgradeBus(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 213;
        int slots = Math.min(18, container.hatchItemSlots());
        int[][] coords = new int[slots][2];
        for (int i = 0; i < slots; i++) {
            coords[i][0] = SLOT_START_X + (i % 3) * 18;
            coords[i][1] = SLOT_START_Y + (i / 3) * 18;
        }
        container.positionOriginal(coords, 0, 8, 131);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && maxDescScroll > 0) {
            descScroll = Math.max(0, Math.min(maxDescScroll, descScroll + (wheel > 0 ? -1 : 1)));
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawStringWithShadow(I18n.format("gui.upgradebus.title"), 7, 5, 0xFFFFFF);

        List<String> lines = new ArrayList<>();
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < container.hatchItemSlots(); i++) {
            ItemStack stack = container.getSlot(i).getStack();
            if (!stack.isEmpty()) stacks.add(stack);
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("crafttweaker")) {
            com.shiver.mmceu.compat.crafttweaker.upgrade.UpgradeDescriptions.appendBus(stacks,
                    name -> I18n.format("gui.upgradebus.applied", name), lines);
        } else {
            for (ItemStack stack : stacks) lines.add(I18n.format("gui.upgradebus.applied", stack.getDisplayName()));
        }
        if (lines.isEmpty()) {
            lines.add(I18n.format("gui.upgradebus.bounded.empty"));
        }

        int maxW = (int) (89 / FONT_SCALE);
        List<String> wrapped = new ArrayList<>();
        for (String line : lines) {
            wrapped.addAll(fontRenderer.listFormattedStringToWidth(line, maxW));
        }

        maxDescScroll = Math.max(0, wrapped.size() - MAX_DESC_LINES);
        descScroll = Math.max(0, Math.min(descScroll, maxDescScroll));

        GlStateManager.pushMatrix();
        GlStateManager.scale(FONT_SCALE, FONT_SCALE, 1.0F);
        int y = (int) (20 / FONT_SCALE);
        int x = (int) (68 / FONT_SCALE);
        for (int i = 0; i < MAX_DESC_LINES && (descScroll + i) < wrapped.size(); i++) {
            fontRenderer.drawStringWithShadow(wrapped.get(descScroll + i), x, y + i * 10, 0xFFFFFF);
        }
        GlStateManager.popMatrix();

        if (maxDescScroll > 0) {
            int barX = 156, barTop = 17, barH = 107;
            Gui.drawRect(barX, barTop, barX + 10, barTop + barH, 0x44000000);
            int thumbH = Math.max(12, barH * MAX_DESC_LINES / wrapped.size());
            int thumbY = barTop + (barH - thumbH) * descScroll / maxDescScroll;
            Gui.drawRect(barX + 1, thumbY, barX + 9, thumbY + thumbH, 0xCCFFFFFF);
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_UPGRADE_BUS);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);

        // Original 7f046221 stamps 18x18 slot frames from UV (7, 130) for each upgrade slot.
        int slots = Math.min(18, container.hatchItemSlots());
        for (int i = 0; i < slots; i++) {
            int sx = SLOT_START_X + (i % 3) * 18;
            int sy = SLOT_START_Y + (i / 3) * 18;
            this.drawTexturedModalRect(guiLeft + sx - 1, guiTop + sy - 1, 7, 130, 18, 18);
        }
    }
}
