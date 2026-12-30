package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.client.gui.hatch.GuiContainerBase;
import com.shiver.mmceu.compat.ae2.network.PktPatternAction;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.Collections;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import org.lwjgl.input.Mouse;

abstract class GuiMETankBus<T> extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation TEX_INPUT = new ResourceLocation("mmceu", "textures/gui/mefluidinputbus.png");
    private static final ResourceLocation TEX_OUTPUT =
            new ResourceLocation("mmceu", "textures/gui/mefluidoutputbus.png");
    static final int TANKS = 9;

    final boolean output;
    final int tankY;
    GuiButton flushBtn;

    GuiMETankBus(HatchContainer container) {
        super(container);
        this.output = container.hatch().spec().role() == HatchRole.OUTPUT;
        this.xSize = 176;
        this.ySize = output ? 204 : 231;
        this.tankY = output ? 26 : 53;
        container.positionOriginal(null, 0, 8, output ? 112 : 149);
    }

    public boolean isOutput() {
        return output;
    }

    protected abstract String titleKey();

    protected abstract int defaultTarget();

    @Nullable
    protected abstract T configuredResource(int index);

    @Nullable
    protected abstract T tankResource(NBTTagCompound data, int index, long amount);

    protected abstract String localizedName(T resource);

    protected abstract void drawResourceIcon(T resource, int x, int y, int height);

    protected abstract void clearConfigSlot(int index);

    protected abstract boolean tryDropCarriedItem(int index, ItemStack carried);

    void sendGhostTemplate(int index, String filterPrefix, ItemStack template, String label, int target) {
        container.syncedData().removeTag(filterPrefix + index);
        container.syncedData().removeTag(filterPrefix + "Amt" + index);
        container.filters.drop(index, template.isEmpty() ? null : template, template.isEmpty() ? "" : label, target);
        MMCEUNetwork.CHANNEL.sendToServer(HatchAction.setTemplate(container.windowId, index, target, template));
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        if (output) {
            flushBtn = addButton(new GuiButton(0, guiLeft - 18, guiTop + 8, 16, 16, "E"));
        }
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (output && button.id == 0) {
            MMCEUNetwork.CHANNEL.sendToServer(
                    new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
        }
    }

    public int configSlotAt(int mouseX, int mouseY) {
        if (output) {
            return -1;
        }
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                return i;
            }
        }
        return -1;
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        int idx = configSlotAt(mouseX, mouseY);
        if (idx >= 0) {
            if (mouseButton == 1) {
                clearConfigSlot(idx);
                return;
            }
            if (tryDropCarriedItem(idx, mc.player.inventory.getItemStack())) {
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (output || wheel == 0) {
            return;
        }
        int mx = Mouse.getEventX() * width / mc.displayWidth;
        int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
        int index = configSlotAt(mx, my);
        if (index < 0 || container.filterTarget(index) <= 0) {
            return;
        }
        int steps = Integer.signum(wheel) * (isShiftKeyDown() ? 10 : 1);
        MMCEUNetwork.CHANNEL.sendToServer(HatchAction.scrollTank(container.windowId, index, steps));
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (output && flushBtn != null && flushBtn.isMouseOver()) {
            drawHoveringText(
                    Collections.singletonList(I18n.format("gui.mepatternprovider.return_items")), mouseX, mouseY);
            return;
        }
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (rx >= sx && rx < sx + 16 && ry >= tankY && ry < tankY + 68) {
                long amount = data.getLong("Amount" + i);
                long cap = data.getLong("Capacity" + i);
                T stored = tankResource(data, i, amount);
                String text = stored != null && amount > 0
                        ? localizedName(stored) + ": " + formatNumber(amount) + " mB"
                        : I18n.format("tooltip.fluidhatch.empty")
                                + (cap > 0 ? " (0 / " + formatNumber(cap) + " mB)" : "");
                drawHoveringText(Collections.singletonList(text), mouseX, mouseY);
                return;
            }
            if (!output && rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                T filter = configuredResource(i);
                if (filter != null) {
                    drawHoveringText(
                            Collections.singletonList(
                                    localizedName(filter) + ": " + formatNumber(container.filterTarget(i)) + " mB"),
                            mouseX,
                            mouseY);
                    return;
                }
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawString(I18n.format(titleKey()), 8, output ? 8 : 6, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, output ? ySize - 104 : ySize - 93, 0x404040);

        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (!output) {
                T filter = configuredResource(i);
                if (filter != null) {
                    drawResourceIcon(filter, sx, 35, 16);
                    drawTarget(i, sx);
                }
            }
            long amount = data.getLong("Amount" + i);
            long rawCap = data.getLong("Capacity" + i);
            long visualCap = rawCap >= Integer.MAX_VALUE
                    ? (!output && container.filterTarget(i) > 0
                            ? container.filterTarget(i)
                            : Math.max(amount, (long) Math.max(1, defaultTarget())))
                    : Math.max(1L, rawCap);
            T stored = tankResource(data, i, amount);
            if (stored != null && amount > 0) {
                int h = Math.max(
                        1, MathHelper.ceil(MathHelper.clamp((float) amount / (float) visualCap, 0F, 1F) * 68F));
                drawResourceIcon(stored, sx, tankY + 68 - h, h);
            }
        }
    }

    void drawIcon(TextureAtlasSprite sprite, int color, int x, int y, int height) {
        GlStateManager.color(((color >> 16) & 255) / 255F, ((color >> 8) & 255) / 255F, (color & 255) / 255F, 1F);
        mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
        drawTexturedModalRect(x, y, sprite == null ? mc.getTextureMapBlocks().getMissingSprite() : sprite, 16, height);
        GlStateManager.color(1F, 1F, 1F, 1F);
    }

    static String compactAmount(int amount) {
        if (amount < 10000) {
            return Integer.toString(amount);
        }
        int scale = amount >= 1000000000 ? 1000000000 : amount >= 1000000 ? 1000000 : 1000;
        String unit = scale == 1000000000 ? "G" : scale == 1000000 ? "M" : "k";
        int whole = amount / scale;
        int tenth = (amount % scale) / (scale / 10);
        return whole + (whole < 100 && tenth != 0 ? "." + tenth : "") + unit;
    }

    void drawTarget(int index, int x) {
        String label = compactAmount(container.filterTarget(index));
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 16, 45, 200);
        GlStateManager.scale(0.5F, 0.5F, 1F);
        fontRenderer.drawStringWithShadow(label, -fontRenderer.getStringWidth(label), 0, 0xFFFFFFFF);
        GlStateManager.popMatrix();
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(output ? TEX_OUTPUT : TEX_INPUT);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
