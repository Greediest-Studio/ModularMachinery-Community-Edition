package com.shiver.mmceu.client.gui.me;

import com.shiver.mmceu.client.gui.container.HatchContainer;
import com.shiver.mmceu.core.config.MMCEUConfig;
import javax.annotation.Nullable;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;

public final class GuiMEFluidBus extends GuiMETankBus<FluidStack> {
    public GuiMEFluidBus(HatchContainer container) {
        super(container);
    }

    public void dropGhost(int index, ItemStack stack) {
        if (output || index < 0 || index >= container.filterCount) {
            return;
        }
        ItemStack copy = stack.copy();
        int target = copy.isEmpty()
                ? 0
                : Math.min(Math.max(1, defaultTarget()), container.hatch().maxFilterTarget());
        if (!copy.isEmpty()) {
            copy.setCount(1);
        }
        sendGhostTemplate(index, "FluidFilter", copy, copy.isEmpty() ? "" : copy.getDisplayName(), target);
    }

    @Override
    protected String titleKey() {
        return output ? "gui.mefluidoutputbus.title" : "gui.mefluidinputbus.title";
    }

    @Override
    protected int defaultTarget() {
        return MMCEUConfig.current.hatches.meFluidBusDefaultTarget;
    }

    @Override
    @Nullable
    protected FluidStack configuredResource(int index) {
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
    @Nullable
    protected FluidStack tankResource(NBTTagCompound data, int index, long amount) {
        String name = data.getString("Fluid" + index);
        Fluid fluid = name.isEmpty() ? null : FluidRegistry.getFluid(name);
        return fluid == null || amount <= 0 ? null : new FluidStack(fluid, (int) Math.min(Integer.MAX_VALUE, amount));
    }

    @Override
    protected String localizedName(FluidStack resource) {
        return resource.getLocalizedName();
    }

    @Override
    protected void drawResourceIcon(FluidStack stack, int x, int y, int height) {
        Fluid fluid = stack.getFluid();
        ResourceLocation still = fluid.getStill(stack);
        TextureAtlasSprite sprite =
                still == null ? null : mc.getTextureMapBlocks().getAtlasSprite(still.toString());
        drawIcon(sprite, fluid.getColor(stack), x, y, height);
    }

    @Override
    protected void clearConfigSlot(int index) {
        dropGhost(index, ItemStack.EMPTY);
    }

    @Override
    protected boolean tryDropCarriedItem(int index, ItemStack carried) {
        if (!carried.isEmpty() && FluidUtil.getFluidContained(carried) != null) {
            dropGhost(index, carried);
            return true;
        }
        return false;
    }
}
