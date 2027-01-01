package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.Objects;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.FluidTankProperties;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

/** Only the converted energy is part of the machine inventory. The fuel tank is a Forge port. */
public final class LiquidEnergizerBehavior implements HatchBehavior, IFluidHandler {
    private final MMCEUConfig.ProcessingConfig config;
    private HatchContext host;
    private LongEnergyStorage energy;
    private FluidStack template;
    private long amount;

    public LiquidEnergizerBehavior(MMCEUConfig.ProcessingConfig config) {
        this.config = config;
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
        energy = Objects.requireNonNull(
                ((TileHatch) ctx).findStorageHandler(LongEnergyStorage.class),
                "Liquid energizer requires an energy buffer");
    }

    private long ratio() {
        return template == null ? 0 : config.ratio(template.getFluid().getName());
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (amount == 0) {
            return;
        }
        long rate = ratio();
        if (rate <= 0) {
            return;
        }
        long room = energy.getCapacityLong() - energy.getEnergyLong();
        long converted = Math.min(amount, room / rate);
        if (converted > 0) {
            ctx.batchChanges(() -> {
                consume(converted);
                energy.setEnergyLong(energy.getEnergyLong() + converted * rate);
            });
        }
    }

    private void consume(long volume) {
        amount -= volume;
        if (amount == 0) {
            template = null;
        }
        host.notifyContentChanged(ResourceMask.FLUID);
    }

    @Override
    public int fill(FluidStack resource, boolean execute) {
        if (resource == null
                || resource.amount <= 0
                || config.ratio(resource.getFluid().getName()) <= 0
                || (template != null && !template.isFluidEqual(resource))) {
            return 0;
        }
        int accepted = (int) Math.min(resource.amount, Math.max(0, config.fluidCapacity - amount));
        if (execute && accepted > 0) {
            if (template == null) {
                template = new FluidStack(resource, 1);
            }
            amount += accepted;
            host.notifyContentChanged(ResourceMask.FLUID);
        }
        return accepted;
    }

    @Override
    public FluidStack drain(FluidStack resource, boolean execute) {
        return template != null && template.isFluidEqual(resource) ? drain(resource.amount, execute) : null;
    }

    @Override
    public FluidStack drain(int max, boolean execute) {
        if (template == null || max <= 0) {
            return null;
        }
        FluidStack stack = new FluidStack(template, (int) Math.min(max, amount));
        if (execute) {
            consume(stack.amount);
        }
        return stack;
    }

    @Override
    public IFluidTankProperties[] getTankProperties() {
        return new IFluidTankProperties[] {
            new FluidTankProperties(
                    drain(Integer.MAX_VALUE, false), (int) Math.min(Integer.MAX_VALUE, config.fluidCapacity)) {
                @Override
                public boolean canFillFluidType(FluidStack fluid) {
                    return fluid != null
                            && config.ratio(fluid.getFluid().getName()) > 0
                            && (template == null || template.isFluidEqual(fluid));
                }
            }
        };
    }

    @Override
    public <T> T getCapability(HatchContext ctx, Capability<T> cap, EnumFacing side) {
        return cap != null && cap == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY
                ? CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY.cast(this)
                : null;
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, EntityPlayerMP player, HatchGuiAction action) {
        if (action.type() != HatchGuiAction.Type.TANK_INTERACT || player == null) {
            return false;
        }
        if (StorageBehavior.interactFluidTank(this, player.inventory, player)) {
            player.updateHeldItem();
        }
        return true;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        if (template != null) {
            tag.setTag("Fuel", template.writeToNBT(new NBTTagCompound()));
        }
        tag.setLong("Amount0", amount);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        template = FluidStack.loadFluidStackFromNBT(tag.getCompoundTag("Fuel"));
        amount = template == null ? 0 : Math.min(config.fluidCapacity, Math.max(0, tag.getLong("Amount0")));
        if (amount == 0) {
            template = null;
        }
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        writeToNbt(ctx, tag);
        tag.setLong("Capacity0", config.fluidCapacity);
        tag.setLong("Ratio", ratio());
    }
}
