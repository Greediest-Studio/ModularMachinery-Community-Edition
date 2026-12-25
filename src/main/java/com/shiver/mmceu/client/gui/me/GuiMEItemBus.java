package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.client.gui.container.GhostFilterModel;
import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.gui.hatch.GuiContainerBase;
import com.shiver.mmceu.compat.ae2.network.PktPatternAction;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

public final class GuiMEItemBus extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation TEXTURES_INPUT_BUS =
            new ResourceLocation("mmceu", "textures/gui/meiteminputbus.png");
    public static final ResourceLocation TEXTURES_OUTPUT_BUS =
            new ResourceLocation("appliedenergistics2", "textures/guis/skychest.png");
    private static final int INPUT_CONFIG_X = 8, INPUT_CONFIG_Y = 35;
    private static final int INPUT_STORED_X = 98, INPUT_STORED_Y = 35;
    private static final int OUTPUT_STORED_X = 8, OUTPUT_STORED_Y = 24;

    private final boolean output;
    private GuiButton flushBtn;
    private GuiButton stackSizeBtn;

    public GuiMEItemBus(HatchContainer container) {
        super(container);
        this.output = container.hatch().spec().role() == HatchRole.OUTPUT;
        this.xSize = 176;
        if (output) {
            this.ySize = 195;
            int count = Math.min(36, container.hatchItemSlots());
            int[][] coords = new int[count][2];
            for (int i = 0; i < count; i++) {
                coords[i][0] = OUTPUT_STORED_X + (i % 9) * 18;
                coords[i][1] = OUTPUT_STORED_Y + (i / 9) * 18;
            }
            container.positionOriginal(coords, 0, 8, 113);
        } else {
            this.ySize = 204;
            int count = Math.min(16, container.hatchItemSlots());
            int[][] coords = new int[count][2];
            for (int i = 0; i < count; i++) {
                coords[i][0] = INPUT_STORED_X + (i % 4) * 18;
                coords[i][1] = INPUT_STORED_Y + (i / 4) * 18;
            }
            container.positionOriginal(coords, 0, 8, 123);
        }
    }

    public boolean isOutput() {
        return output;
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (output) {
            flushBtn = addButton(new GuiButton(0, guiLeft - 18, guiTop + 8, 16, 16, "E"));
            stackSizeBtn = addButton(new GuiButton(1, guiLeft - 18, guiTop + 26, 16, 16, "S"));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (output && button.id == 0) {
            MMCEUNetwork.CHANNEL.sendToServer(
                    new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
        } else if (output && button.id == 1) {
            mc.displayGuiScreen(new GuiMEItemOutputBusStackSize(this));
        }
    }

    public int configSlotAt(int mouseX, int mouseY) {
        if (output) {
            return -1;
        }
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        for (int i = 0; i < Math.min(16, container.filterCount); i++) {
            int sx = INPUT_CONFIG_X + (i % 4) * 18;
            int sy = INPUT_CONFIG_Y + (i / 4) * 18;
            if (rx >= sx && rx < sx + 16 && ry >= sy && ry < sy + 16) {
                return i;
            }
        }
        return -1;
    }

    public void dropGhost(int index, ItemStack stack) {
        if (output || index < 0 || index >= container.filterCount) {
            return;
        }
        ItemStack copy = stack.copy();
        int count = copy.isEmpty() ? 0 : Math.min(65535, Math.max(1, copy.getCount()));
        if (!copy.isEmpty()) {
            copy.setCount(1);
        }
        container.filters.drop(index, copy.isEmpty() ? null : copy, copy.isEmpty() ? "" : copy.getDisplayName(), count);
        MMCEUNetwork.CHANNEL.sendToServer(
                new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, count, copy));
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        int idx = configSlotAt(mouseX, mouseY);
        if (idx >= 0) {
            if (mouseButton == 1) {
                if (container.filters.count(idx) <= 1 || isShiftKeyDown()) {
                    dropGhost(idx, ItemStack.EMPTY);
                } else {
                    adjustMarked(idx, -1, false, false);
                }
                return;
            }
            ItemStack carried = mc.player.inventory.getItemStack();
            if (!carried.isEmpty()) {
                dropGhost(idx, carried);
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (!output && wheel != 0) {
            int mx = Mouse.getEventX() * this.width / this.mc.displayWidth;
            int my = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;
            int idx = configSlotAt(mx, my);
            if (idx >= 0) {
                adjustMarked(idx, wheel, isShiftKeyDown(), isCtrlKeyDown());
            }
        }
    }

    private void adjustMarked(int index, int wheel, boolean shift, boolean ctrl) {
        ItemStack template = container.filters.template(index);
        if (template == null) {
            return;
        }
        int old = container.filters.count(index);
        int next = GhostFilterModel.adjustMarkedItems(old, wheel, shift, ctrl);
        if (next == old) {
            return;
        }
        container.filters.drop(index, template, template.getDisplayName(), next);
        MMCEUNetwork.CHANNEL.sendToServer(
                new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, next, template));
    }

    @Override
    public List<String> getItemToolTip(ItemStack stack) {
        List<String> lines = super.getItemToolTip(stack);
        Slot slot = getSlotUnderMouse();
        if (slot != null
                && slot.slotNumber >= 0
                && slot.slotNumber < container.hatchItemSlots()
                && slot.getStack() == stack) {
            lines.add("§7"
                    + I18n.format("gui.meitembus.item_cached", formatNumber(container.bufferCount(slot.slotNumber))));
        }
        return lines;
    }

    private void drawMarkedTooltip(ItemStack ghost, int index, int x, int y) {
        List<String> lines = super.getItemToolTip(ghost);
        lines.add("§7" + I18n.format("gui.meiteminputbus.items_marked", formatNumber(container.filters.count(index))));
        lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action"));
        boolean shift = isShiftKeyDown(), ctrl = isCtrlKeyDown();
        if (shift && ctrl) {
            lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action.multiply", "Shift + Ctrl"));
            lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action.divide", "Shift + Ctrl"));
        } else if (shift || ctrl) {
            String key = ctrl ? "Ctrl" : "Shift";
            int step = ctrl ? 100 : 10;
            lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action.increase", key, step));
            lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action.decrease", key, step));
        } else {
            lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action.increase.normal"));
            lines.add("§7" + I18n.format("gui.meiteminputbus.inv_action.decrease.normal"));
        }
        drawHoveringText(lines, x, y);
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (output && flushBtn != null && flushBtn.isMouseOver()) {
            drawHoveringText(
                    Collections.singletonList(I18n.format("gui.mepatternprovider.return_items")), mouseX, mouseY);
            return;
        }
        if (output && stackSizeBtn != null && stackSizeBtn.isMouseOver()) {
            drawHoveringText(Collections.singletonList(I18n.format("gui.meitembus.stack_size.config")), mouseX, mouseY);
            return;
        }
        int idx = configSlotAt(mouseX, mouseY);
        if (idx >= 0) {
            ItemStack ghost = container.filters.template(idx);
            if (ghost != null) {
                drawMarkedTooltip(ghost, idx, mouseX, mouseY);
                return;
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        for (int i = 0; i < container.hatchItemSlots(); i++) {
            Slot slot = container.getSlot(i);
            if (slot.isEnabled() && slot.getHasStack()) {
                drawCount(container.bufferCount(i), slot.xPos, slot.yPos);
            }
        }
        if (output) {
            fontRenderer.drawString(I18n.format("gui.meitemoutputbus.title"), 8, 8, 0x404040);
            fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 94, 0x404040);
            return;
        }
        fontRenderer.drawString(I18n.format("gui.meiteminputbus.title"), 8, 8, 0x404040);
        fontRenderer.drawString(I18n.format("gui.meiteminputbus.config"), 8, 24, 0x404040);
        fontRenderer.drawString(I18n.format("gui.meiteminputbus.stored"), 97, 24, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 93, 0x404040);

        for (int i = 0; i < Math.min(16, container.filterCount); i++) {
            ItemStack ghost = container.filters.template(i);
            if (ghost == null) {
                continue;
            }
            int sx = INPUT_CONFIG_X + (i % 4) * 18;
            int sy = INPUT_CONFIG_Y + (i / 4) * 18;
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(ghost, sx, sy);
            RenderHelper.disableStandardItemLighting();
            drawCount(container.filters.count(i), sx, sy);
        }
    }

    private void drawCount(int count, int x, int y) {
        if (count <= 0) {
            return;
        }
        String label = GuiMETankBus.compactAmount(count);
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 16, y + 11, 200);
        GlStateManager.scale(0.5F, 0.5F, 1);
        fontRenderer.drawStringWithShadow(label, -fontRenderer.getStringWidth(label), 0, 0xFFFFFF);
        GlStateManager.popMatrix();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(output ? TEXTURES_OUTPUT_BUS : TEXTURES_INPUT_BUS);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
