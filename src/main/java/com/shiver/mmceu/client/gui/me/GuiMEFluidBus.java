package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.client.gui.container.HatchAction;
import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import java.io.IOException;
import java.util.Collections;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.I18n;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;

public final class GuiMEFluidBus extends GuiMETankBus {
    public GuiMEFluidBus(HatchContainer container) {
        super(container);
    }

    public void dropGhost(int index, ItemStack stack) {
        if (output || index < 0 || index >= container.filterCount) {
            return;
        }
        ItemStack copy = stack.copy();
        int defaultTarget = Math.max(1, MMCEUConfig.current.hatches.meFluidBusDefaultTarget);
        int target =
                copy.isEmpty() ? 0 : Math.min(defaultTarget, container.hatch().maxFilterTarget());
        if (!copy.isEmpty()) {
            copy.setCount(1);
        }
        container.syncedData().removeTag("FluidFilter" + index);
        container.syncedData().removeTag("FluidFilterAmt" + index);
        container.filters.drop(
                index, copy.isEmpty() ? null : copy, copy.isEmpty() ? "" : copy.getDisplayName(), target);
        MMCEUNetwork.CHANNEL.sendToServer(
                new HatchAction(container.windowId, HatchAction.Kind.TEMPLATE, index, target, copy));
    }

    private void drawFluidIcon(FluidStack stack, int x, int y, int h) {
        Fluid fluid = stack.getFluid();
        net.minecraft.util.ResourceLocation still = fluid.getStill(stack);
        TextureAtlasSprite sprite =
                still == null ? null : mc.getTextureMapBlocks().getAtlasSprite(still.toString());
        drawIcon(sprite, fluid.getColor(stack), x, y, h);
    }

    private FluidStack configuredFluid(int index) {
        NBTTagCompound data = container.syncedData();
        String name = data.getString("FluidFilter" + index);
        Fluid fluid = name.isEmpty() ? null : FluidRegistry.getFluid(name);
        if (fluid != null) {
            NBTTagCompound tag =
                    data.hasKey("FluidFilterTag" + index) ? data.getCompoundTag("FluidFilterTag" + index) : null;
            return new FluidStack(fluid, container.filterTarget(index), tag);
        }
        ItemStack ghost = container.filters.template(index);
        return ghost == null ? null : FluidUtil.getFluidContained(ghost);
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
                String name = data.getString("Fluid" + i);
                Fluid fluid = name.isEmpty() ? null : FluidRegistry.getFluid(name);
                String text = fluid != null && amount > 0
                        ? fluid.getLocalizedName(new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount)))
                                + ": " + formatNumber(amount) + " mB"
                        : I18n.format("tooltip.fluidhatch.empty")
                                + (cap > 0 ? " (0 / " + formatNumber(cap) + " mB)" : "");
                drawHoveringText(Collections.singletonList(text), mouseX, mouseY);
                return;
            }
            if (!output && rx >= sx && rx < sx + 16 && ry >= 35 && ry < 51) {
                FluidStack filter = configuredFluid(i);
                if (filter != null) {
                    drawHoveringText(
                            Collections.singletonList(
                                    filter.getLocalizedName() + ": " + formatNumber(container.filterTarget(i)) + " mB"),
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
        fontRenderer.drawString(
                I18n.format(output ? "gui.mefluidoutputbus.title" : "gui.mefluidinputbus.title"),
                8,
                output ? 8 : 6,
                0x404040);
        fontRenderer.drawString(I18n.format("container.inventory"), 8, output ? ySize - 104 : ySize - 93, 0x404040);

        NBTTagCompound data = container.syncedData();
        for (int i = 0; i < TANKS; i++) {
            int sx = 8 + i * 18;
            if (!output) {
                FluidStack filter = configuredFluid(i);
                if (filter != null) {
                    drawFluidIcon(filter, sx, 35, 16);
                    drawTarget(i, sx);
                }
            }
            long amount = data.getLong("Amount" + i);
            long rawCap = data.getLong("Capacity" + i);
            long visualCap = rawCap >= Integer.MAX_VALUE
                    ? (!output && container.filterTarget(i) > 0
                            ? container.filterTarget(i)
                            : Math.max(amount, (long) Math.max(1, MMCEUConfig.current.hatches.meFluidBusDefaultTarget)))
                    : Math.max(1L, rawCap);
            String name = data.getString("Fluid" + i);
            Fluid fluid = name.isEmpty() ? null : FluidRegistry.getFluid(name);
            if (fluid != null && amount > 0) {
                FluidStack fs = new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount));
                int h = Math.max(
                        1, MathHelper.ceil(MathHelper.clamp((float) amount / (float) visualCap, 0F, 1F) * 68F));
                drawFluidIcon(fs, sx, tankY + 68 - h, h);
            }
        }
    }
}
