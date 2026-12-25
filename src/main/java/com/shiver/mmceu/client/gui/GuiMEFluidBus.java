package com.shiver.mmceu.client.gui;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.compat.ae2.PktPatternAction;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;

import java.io.IOException;
import java.util.Collections;

/**
 * Restored original MMCE ME Fluid Input/Output Bus GUI:
 * - Input bus: mefluidinputbus.png (176x231, 9 config at y=35, 9 tanks at y=53..121, inv (8,149))
 * - Output bus: mefluidoutputbus.png (176x204, no config slots, 9 tanks at y=26..94, inv (8,112))
 */
public final class GuiMEFluidBus extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation TEX_INPUT = new ResourceLocation("mmceu", "textures/gui/mefluidinputbus.png");
    private static final ResourceLocation TEX_OUTPUT = new ResourceLocation("mmceu", "textures/gui/mefluidoutputbus.png");
    private static final int TANKS = 9;

    private final boolean output;
    private final int tankY;
    private GuiButton flushBtn;

    public GuiMEFluidBus(HatchContainer container) {
        super(container);
        this.output = container.hatch().spec().role() == HatchRole.OUTPUT;
        this.xSize = 176;
        this.ySize = output ? 204 : 231;
        this.tankY = output ? 26 : 53;
        container.positionOriginal(null, 0, 8, output ? 112 : 149);
    }

    public boolean isOutput() { return output; }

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
            MMCEUNetwork.CHANNEL.sendToServer(new PktPatternAction(container.hatch().getPos(), PktPatternAction.RETURN_RESIDUAL));
        }
    }

    public int configSlotAt(int mouseX, int mouseY) {
        if (output) return -1;
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) return i;
        }
        return -1;
    }

    public void dropGhost(int index, ItemStack stack) {
        if (output || index < 0 || index >= container.filterCount) return;
        ItemStack copy = stack.copy();
        int target = copy.isEmpty() ? 0 : 16000;
        if (!copy.isEmpty()) copy.setCount(1);
        container.filters.drop(index, copy.isEmpty() ? null : copy, copy.isEmpty() ? "" : copy.getDisplayName(), target);
        MMCEUNetwork.CHANNEL.sendToServer(new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, target, copy));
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
            if (!carried.isEmpty() && FluidUtil.getFluidContained(carried) != null) {
                dropGhost(idx, carried);
                return;
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        if (output && flushBtn != null && flushBtn.isMouseOver()) {
            drawHoveringText(Collections.singletonList(I18n.format("gui.mepatternprovider.return_items")), mouseX, mouseY);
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
                String name = data.getString("Fluid" + i);
                Fluid fluid = name.isEmpty() ? null : FluidRegistry.getFluid(name);
                String text = fluid != null && amount > 0
                        ? fluid.getLocalizedName(new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount)))
                        + ": " + formatNumber(amount) + " mB"
                        : I18n.format("tooltip.fluidhatch.empty") + (cap > 0 ? " (0 / " + formatNumber(cap) + " mB)" : "");
                drawHoveringText(Collections.singletonList(text), mouseX, mouseY);
                return;
            }
            if (!output && rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                ItemStack ghost = container.filters.template(i);
                if (ghost != null) {
                    drawHoveringText(Collections.singletonList(ghost.getDisplayName()), mouseX, mouseY);
                    return;
                }
            }
        }
        super.renderHoveredToolTip(mouseX, mouseY);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        fontRenderer.drawString(I18n.format(output ? "gui.mefluidoutputbus.title" : "gui.mefluidinputbus.title"),
                8, output ? 8 : 6, 0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, output ? ySize - 104 : ySize - 93, 0x404040);

        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (!output) {
                ItemStack ghost = container.filters.template(i);
                if (ghost != null) {
                    RenderHelper.enableGUIStandardItemLighting();
                    itemRender.renderItemAndEffectIntoGUI(ghost, sx, 35);
                    RenderHelper.disableStandardItemLighting();
                }
            }
            long amount = data.getLong("Amount" + i);
            long rawCap = data.getLong("Capacity" + i);
            long visualCap = rawCap >= Integer.MAX_VALUE
                    ? (!output && container.filters.count(i) > 0 ? container.filters.count(i) : Math.max(amount, 16000L))
                    : Math.max(1L, rawCap);
            String name = data.getString("Fluid" + i);
            Fluid fluid = name.isEmpty() ? null : FluidRegistry.getFluid(name);
            if (fluid != null && amount > 0) {
                FluidStack fs = new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount));
                int color = fluid.getColor(fs);
                GlStateManager.color(((color >> 16) & 0xFF) / 255F, ((color >> 8) & 0xFF) / 255F, (color & 0xFF) / 255F, 1F);
                int h = Math.max(1, MathHelper.ceil(MathHelper.clamp((float) amount / (float) visualCap, 0F, 1F) * 68F));
                ResourceLocation still = fluid.getStill(fs);
                TextureAtlasSprite sprite = still == null ? mc.getTextureMapBlocks().getMissingSprite()
                        : mc.getTextureMapBlocks().getAtlasSprite(still.toString());
                mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                drawTexturedModalRect(sx, tankY + 68 - h, sprite, 16, h);
                GlStateManager.color(1F, 1F, 1F, 1F);
            }
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(output ? TEX_OUTPUT : TEX_INPUT);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
