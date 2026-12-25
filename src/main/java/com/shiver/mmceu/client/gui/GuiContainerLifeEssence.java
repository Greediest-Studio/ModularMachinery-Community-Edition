package com.shiver.mmceu.client.gui;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

/** Restored original ModularMagic Life Essence Hatch GUI using textures/gui/inventory_tiny.png. */
public final class GuiContainerLifeEssence extends GuiContainerBase<HatchContainer> {
    private static final ResourceLocation TEXTURE = new ResourceLocation("mmceu", "textures/gui/inventory_tiny.png");

    public GuiContainerLifeEssence(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        container.positionOriginal(new int[][]{{81, 30}}, 0, 8, 84);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        NBTTagCompound data = container.syncedData();
        long amount = data.getLong("Amount");
        long cap = data.getLong("Capacity");
        String label = I18n.format("info.modularmachinery.lifeessence") + ": " + formatNumber(amount) + " / " + formatNumber(cap) + " LP";
        fontRenderer.drawString(label, 8, 6, 0x404040);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURE);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
