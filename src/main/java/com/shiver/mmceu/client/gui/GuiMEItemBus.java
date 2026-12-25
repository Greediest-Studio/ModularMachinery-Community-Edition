package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.compat.ae2.PktPatternAction;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.Collections;

/**
 * Restored original MMCE ME Item Input/Output Bus GUI:
 * - Input bus: textures/gui/meiteminputbus.png (176x204, 4x4 config at (8,35), 4x4 stored at (98,35), inv (8,123))
 * - Output bus: appliedenergistics2:textures/guis/skychest.png (176x195, 4x9 stored at (8,24), inv (8,113))
 */
public final class GuiMEItemBus extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation TEXTURES_INPUT_BUS = new ResourceLocation("mmceu", "textures/gui/meiteminputbus.png");
    public static final ResourceLocation TEXTURES_OUTPUT_BUS = new ResourceLocation("appliedenergistics2", "textures/guis/skychest.png");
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

    public boolean isOutput() { return output; }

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
            MMCEUNetwork.CHANNEL.sendToServer(new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
        } else if (output && button.id == 1) {
            mc.displayGuiScreen(new GuiMEItemOutputBusStackSize(this));
        }
    }

    public int configSlotAt(int mouseX, int mouseY) {
        if (output) return -1;
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        for (int i = 0; i < Math.min(16, container.filterCount); i++) {
            int sx = INPUT_CONFIG_X + (i % 4) * 18;
            int sy = INPUT_CONFIG_Y + (i / 4) * 18;
            if (rx >= sx && rx < sx + 16 && ry >= sy && ry < sy + 16) return i;
        }
        return -1;
    }

    public void dropGhost(int index, ItemStack stack) {
        if (output || index < 0 || index >= container.filterCount) return;
        ItemStack copy = stack.copy();
        int count = copy.isEmpty() ? 0 : Math.max(1, copy.getCount());
        if (!copy.isEmpty()) copy.setCount(1);
        container.filters.drop(index, copy.isEmpty() ? null : copy, copy.isEmpty() ? "" : copy.getDisplayName(), count);
        MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, count, copy));
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        int idx = configSlotAt(mouseX, mouseY);
        if (idx >= 0) {
            if (mouseButton == 1) {
                dropGhost(idx, ItemStack.EMPTY);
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
            if (idx >= 0 && container.filters.adjust(idx, wheel, isShiftKeyDown())) {
                ItemStack template = container.filters.template(idx);
                MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE,
                        idx, container.filters.count(idx), template == null ? ItemStack.EMPTY : template));
            }
        }
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (output && flushBtn != null && flushBtn.isMouseOver()) {
            drawHoveringText(Collections.singletonList(I18n.format("gui.mepatternprovider.return_items")), mouseX, mouseY);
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
                drawHoveringText(Collections.singletonList(ghost.getDisplayName() + " x" + container.filters.count(idx)), mouseX, mouseY);
                return;
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        if (output) {
            fontRenderer.drawString(I18n.format("gui.meitemoutputbus.title"), 8, 8, 0x404040);
            fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 94, 0x404040);
            return;
        }
        fontRenderer.drawString(I18n.format("gui.meiteminputbus.title"), 8, 8, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, ySize - 93, 0x404040);

        for (int i = 0; i < Math.min(16, container.filterCount); i++) {
            ItemStack ghost = container.filters.template(i);
            if (ghost == null) continue;
            int sx = INPUT_CONFIG_X + (i % 4) * 18;
            int sy = INPUT_CONFIG_Y + (i / 4) * 18;
            RenderHelper.enableGUIStandardItemLighting();
            itemRender.renderItemAndEffectIntoGUI(ghost, sx, sy);
            RenderHelper.disableStandardItemLighting();
            GlStateManager.pushMatrix();
            GlStateManager.translate(sx + 1, sy + 11, 200);
            GlStateManager.scale(0.5F, 0.5F, 1.0F);
            fontRenderer.drawStringWithShadow(String.valueOf(container.filters.count(i)), 0, 0, 0xFFFFFFFF);
            GlStateManager.popMatrix();
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(output ? TEXTURES_OUTPUT_BUS : TEXTURES_INPUT_BUS);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
