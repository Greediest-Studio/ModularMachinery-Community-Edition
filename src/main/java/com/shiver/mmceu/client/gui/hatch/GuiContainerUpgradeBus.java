package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

public final class GuiContainerUpgradeBus extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation TEXTURES_UPGRADE_BUS =
            new ResourceLocation("mmceu", "textures/gui/guiupgradebus.png");
    private static final float FONT_SCALE = 0.72F;
    private static final int SLOT_START_X = 8;
    private static final int SLOT_START_Y = 17;
    private static final int MAX_DESC_LINES = 14;
    private static final ResourceLocation TABS =
            new ResourceLocation("minecraft", "textures/gui/container/creative_inventory/tabs.png");
    private static final int BAR_X = 156, BAR_Y = 17, BAR_HEIGHT = 106, THUMB_W = 12, THUMB_H = 15;
    private boolean dragging;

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

    private void dragTo(int mouseY) {
        int travel = BAR_HEIGHT - THUMB_H;
        int y = Math.max(0, Math.min(travel, mouseY - guiTop - BAR_Y - THUMB_H / 2));
        descScroll = Math.round(y * (float) maxDescScroll / travel);
    }

    @Override
    protected void mouseClicked(int x, int y, int button) throws IOException {
        if (button == 0
                && maxDescScroll > 0
                && x >= guiLeft + BAR_X
                && x < guiLeft + BAR_X + THUMB_W
                && y >= guiTop + BAR_Y
                && y < guiTop + BAR_Y + BAR_HEIGHT) {
            dragging = true;
            dragTo(y);
            return;
        }
        super.mouseClicked(x, y, button);
    }

    @Override
    protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (dragging) {
            dragTo(y);
        } else {
            super.mouseClickMove(x, y, button, elapsed);
        }
    }

    @Override
    protected void mouseReleased(int x, int y, int button) {
        if (dragging) {
            dragging = false;
        } else {
            super.mouseReleased(x, y, button);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawStringWithShadow(I18n.format("gui.upgradebus.title"), 7, 5, 0xFFFFFF);

        List<String> lines = new ArrayList<>();
        NBTTagList machines = container.syncedData().getTagList("BoundMachines", 10);
        lines.add(
                machines.isEmpty()
                        ? I18n.format("gui.upgradebus.bounded.empty")
                        : I18n.format("gui.upgradebus.bounded", machines.tagCount()));
        for (int i = 0; i < machines.tagCount(); i++) {
            NBTTagCompound entry = machines.getCompoundTagAt(i);
            lines.add(boundMachineName(entry.getString("Id"), entry.getString("Name")) + " (" + entry.getString("Pos")
                    + ")");
        }
        List<ItemStack> stacks = new ArrayList<>();
        for (int i = 0; i < container.hatchItemSlots(); i++) {
            ItemStack stack = container.getSlot(i).getStack();
            if (!stack.isEmpty()) {
                stacks.add(stack);
            }
        }
        if (net.minecraftforge.fml.common.Loader.isModLoaded("crafttweaker")) {
            com.shiver.mmceu.compat.crafttweaker.upgrade.UpgradeDescriptions.appendBus(
                    stacks, name -> I18n.format("gui.upgradebus.applied", name), lines);
        } else {
            for (ItemStack stack : stacks) {
                lines.add(I18n.format("gui.upgradebus.applied", stack.getDisplayName()));
            }
        }
        int maxW = (int) (86 / FONT_SCALE);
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

        int offset = maxDescScroll == 0 ? 0 : descScroll * (BAR_HEIGHT - THUMB_H) / maxDescScroll;
        GlStateManager.color(1, 1, 1, 1);
        mc.getTextureManager().bindTexture(TABS);
        drawTexturedModalRect(BAR_X, BAR_Y + offset, maxDescScroll == 0 ? 244 : 232, 0, THUMB_W, THUMB_H);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_UPGRADE_BUS);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);

        int slots = Math.min(18, container.hatchItemSlots());
        for (int i = 0; i < slots; i++) {
            int sx = SLOT_START_X + (i % 3) * 18;
            int sy = SLOT_START_Y + (i / 3) * 18;
            this.drawTexturedModalRect(guiLeft + sx - 1, guiTop + sy - 1, 7, 130, 18, 18);
        }
    }
}
