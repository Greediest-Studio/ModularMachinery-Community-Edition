package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;

public final class GuiContainerEnergyHatch extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation TEXTURES_ENERGY_HATCH =
            new ResourceLocation("mmceu", "textures/gui/guibar.png");

    public GuiContainerEnergyHatch(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        container.positionOriginal(null, 0, 8, 84);
    }

    static String localizeUnit(String unit) {
        if (unit == null || unit.isEmpty() || "FE".equals(unit)) {
            return "FE";
        }
        int sep = unit.indexOf(' ');
        String base = sep >= 0 ? unit.substring(0, sep) : unit;
        String suffix = sep >= 0 ? unit.substring(sep) : "";
        String lower = base.toLowerCase(Locale.ROOT);
        String jeiKey = "jei.mmceu." + lower;
        if (I18n.hasKey(jeiKey)) {
            return I18n.format(jeiKey) + suffix;
        }
        String infoKey = "info.modularmachinery." + lower.replace("_", "");
        if (I18n.hasKey(infoKey)) {
            return I18n.format(infoKey) + suffix;
        }
        return unit;
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        super.renderHoveredToolTip(mouseX, mouseY);
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        if (rx >= 15 && rx <= 35 && ry >= 10 && ry <= 71) {
            NBTTagCompound data = container.syncedData();
            long current = data.getLong("Amount");
            long max = data.getLong("Capacity");
            String unit = data.getString("Unit");
            if (unit.isEmpty()) {
                unit = "FE";
            }
            List<String> lines = new java.util.ArrayList<>();
            if ("FE".equals(unit)) {
                var cfg = com.shiver.mmceu.core.config.MMCEUConfig.current.client;
                for (var u : com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit.values()) {
                    if ((u == com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit.RF && cfg.energyUnit != u)
                            || (u == com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit.FE
                                    && cfg.energyUnit == com.shiver.mmceu.core.config.MMCEUConfig.EnergyUnit.RF)
                            || !cfg.showEnergy(u)) continue;
                    if (u != cfg.energyUnit
                            && u.name().endsWith("_EU")
                            && !net.minecraftforge.fml.common.Loader.isModLoaded(
                                    u.name().startsWith("IC2") ? "ic2" : "gregtech")) continue;
                    String line = I18n.format(
                            "tooltip.energyhatch.charge",
                            formatNumber(u.display(current)),
                            formatNumber(u.display(max)),
                            u.label());
                    if (u == cfg.energyUnit) lines.add(0, line);
                    else lines.add(line);
                }
            } else lines.add(formatNumber(current) + " / " + formatNumber(max) + " " + localizeUnit(unit));
            if (!lines.isEmpty()) drawHoveringText(lines, mouseX, mouseY);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        NBTTagCompound data = container.syncedData();
        long current = data.getLong("Amount");
        long max = Math.max(1L, data.getLong("Capacity"));
        float pct = MathHelper.clamp((float) current / (float) max, 0.0F, 1.0F);
        int pxFilled = MathHelper.ceil(pct * 61.0F);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_ENERGY_HATCH);
        this.drawTexturedModalRect(15, 10 + 61 - pxFilled, 196, 61 - pxFilled, 20, pxFilled);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_ENERGY_HATCH);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
