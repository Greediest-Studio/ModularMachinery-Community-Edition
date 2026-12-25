package com.shiver.mmceu.client.gui.hatch;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.GlStateManager;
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
import net.minecraftforge.fml.common.Loader;

public final class GuiContainerFluidHatch extends GuiContainerBase<HatchContainer> {
    public static final ResourceLocation TEXTURES_FLUID_HATCH =
            new ResourceLocation("mmceu", "textures/gui/guibar.png");

    public GuiContainerFluidHatch(HatchContainer container) {
        super(container);
        this.xSize = 176;
        this.ySize = 166;
        container.positionOriginal(null, 0, 8, 84);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        if (mouseButton == 0 && rx >= 15 && rx <= 35 && ry >= 10 && ry <= 71) {
            ItemStack held = this.mc.player.inventory.getItemStack();
            if (!held.isEmpty() && FluidUtil.getFluidHandler(held) != null) {
                MMCEUNetwork.CHANNEL.sendToServer(
                        new HatchAction(container.windowId, HatchAction.Kind.CONTROL, 10, 0, ItemStack.EMPTY));
            }
        }
    }

    @Override
    protected void renderHoveredToolTip(int mouseX, int mouseY) {
        super.renderHoveredToolTip(mouseX, mouseY);
        int rx = mouseX - guiLeft;
        int ry = mouseY - guiTop;
        if (rx >= 15 && rx <= 35 && ry >= 10 && ry <= 71) {
            NBTTagCompound data = container.syncedData();
            long amount = data.hasKey("Amount0") ? data.getLong("Amount0") : data.getLong("Amount");
            long capacity = data.hasKey("Capacity0") ? data.getLong("Capacity0") : data.getLong("Capacity");
            String fluidName = data.getString("Fluid0");
            String gasName = data.hasKey("Gas0") ? data.getString("Gas0") : data.getString("Unit");
            List<String> lines = new ArrayList<>();
            if (!fluidName.isEmpty() && amount > 0) {
                if (Loader.isModLoaded("mekanism")) {
                    lines.add(I18n.format("tooltip.fluidhatch.fluid"));
                }
                Fluid fluid = FluidRegistry.getFluid(fluidName);
                String localized = fluid != null
                        ? fluid.getLocalizedName(new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount)))
                        : fluidName;
                lines.add(localized);
                lines.add(I18n.format("tooltip.fluidhatch.tank", formatNumber(amount), formatNumber(capacity)));
            } else if (!gasName.isEmpty() && !"gas".equals(gasName) && amount > 0) {
                lines.add(I18n.format("tooltip.fluidhatch.gas"));
                lines.add(Loader.isModLoaded("mekanism") ? MekanismGasRender.localizedName(gasName) : gasName);
                lines.add(I18n.format("tooltip.fluidhatch.tank.gas", formatNumber(amount), formatNumber(capacity)));
            } else {
                lines.add(I18n.format("tooltip.fluidhatch.empty"));
                lines.add(I18n.format("tooltip.fluidhatch.tank", "0", formatNumber(capacity)));
            }
            drawHoveringText(lines, mouseX, mouseY);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        super.drawGuiContainerForegroundLayer(mouseX, mouseY);
        NBTTagCompound data = container.syncedData();
        long amount = data.hasKey("Amount0") ? data.getLong("Amount0") : data.getLong("Amount");
        long capacity = Math.max(1L, data.hasKey("Capacity0") ? data.getLong("Capacity0") : data.getLong("Capacity"));
        if (amount > 0) {
            float pct = MathHelper.clamp((float) amount / (float) capacity, 0.0F, 1.0F);
            int pxFilled = MathHelper.ceil(pct * 61.0F);
            String fluidName = data.getString("Fluid0");
            Fluid fluid = fluidName.isEmpty() ? null : FluidRegistry.getFluid(fluidName);
            String gasName = data.hasKey("Gas0") ? data.getString("Gas0") : data.getString("Unit");
            if (fluid != null) {
                FluidStack stack = new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount));
                int color = fluid.getColor(stack);
                float r = ((color >> 16) & 0xFF) / 255.0F;
                float g = ((color >> 8) & 0xFF) / 255.0F;
                float b = (color & 0xFF) / 255.0F;
                GlStateManager.color(r, g, b, 1.0F);
                ResourceLocation still = fluid.getStill(stack);
                TextureAtlasSprite sprite = still == null
                        ? mc.getTextureMapBlocks().getMissingSprite()
                        : mc.getTextureMapBlocks().getAtlasSprite(still.toString());
                mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                drawTexturedModalRect(15, 10 + 61 - pxFilled, sprite, 20, pxFilled);
            } else if (Loader.isModLoaded("mekanism") && MekanismGasRender.render(this, gasName, pxFilled)) {
            } else {
                drawRect(15, 10 + 61 - pxFilled, 35, 71, 0xFF3FA8C4);
            }
        }
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_FLUID_HATCH);
        this.drawTexturedModalRect(15, 10, 176, 0, 20, 61);
    }

    private static final class MekanismGasRender {
        static String localizedName(String gasName) {
            try {
                mekanism.api.gas.Gas gas = mekanism.api.gas.GasRegistry.getGas(gasName);
                return gas != null ? gas.getLocalizedName() : gasName;
            } catch (LinkageError | RuntimeException e) {
                return gasName;
            }
        }

        static boolean render(GuiContainerFluidHatch gui, String gasName, int pxFilled) {
            if (gasName == null || gasName.isEmpty() || "gas".equals(gasName)) {
                return false;
            }
            try {
                mekanism.api.gas.Gas gas = mekanism.api.gas.GasRegistry.getGas(gasName);
                if (gas == null) {
                    return false;
                }
                int tint = gas.getTint();
                float r = ((tint >> 16) & 0xFF) / 255.0F;
                float g = ((tint >> 8) & 0xFF) / 255.0F;
                float b = (tint & 0xFF) / 255.0F;
                GlStateManager.color(r, g, b, 1.0F);
                TextureAtlasSprite sprite = gas.getSprite();
                if (sprite == null) {
                    sprite = gui.mc.getTextureMapBlocks().getMissingSprite();
                }
                gui.mc.getTextureManager().bindTexture(TextureMap.LOCATION_BLOCKS_TEXTURE);
                gui.drawTexturedModalRect(15, 10 + 61 - pxFilled, sprite, 20, pxFilled);
                return true;
            } catch (LinkageError | RuntimeException e) {
                return false;
            }
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        this.mc.getTextureManager().bindTexture(TEXTURES_FLUID_HATCH);
        this.drawTexturedModalRect(guiLeft, guiTop, 0, 0, this.xSize, this.ySize);
    }
}
