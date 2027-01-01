package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.FluidTankProperties;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;

/** Identifies an input whose recipe outputs must be routed through the execution's consumption record. */
public final class SelfCycleBehavior implements HatchBehavior {
    @Override
    public boolean handleGuiAction(HatchContext ctx, EntityPlayerMP player, HatchGuiAction action) {
        if (action.type() != HatchGuiAction.Type.TANK_INTERACT || player == null) {
            return false;
        }
        FlatFluidStorage tanks = ((TileHatch) ctx).manualTank();
        int slot = action.index();
        if (slot < 0 || slot >= tanks.getTankCount()) {
            return true;
        }
        IFluidHandler port = new IFluidHandler() {
            @Override
            public IFluidTankProperties[] getTankProperties() {
                return new IFluidTankProperties[] {
                    new FluidTankProperties(tanks.getTankDirect(slot), tanks.getTankCapacity(slot))
                };
            }

            @Override
            public int fill(FluidStack stack, boolean execute) {
                return tanks.fillTank(slot, stack, execute);
            }

            @Override
            public FluidStack drain(FluidStack stack, boolean execute) {
                return stack != null && stack.isFluidEqual(tanks.getTankDirect(slot))
                        ? drain(stack.amount, execute)
                        : null;
            }

            @Override
            public FluidStack drain(int max, boolean execute) {
                FluidStack fluid = tanks.getTankDirect(slot);
                if (max <= 0 || fluid == null) {
                    return null;
                }
                FluidStack result = new FluidStack(fluid, Math.min(fluid.amount, max));
                return tanks.consumeExact(slot, fluid, result.amount, !execute) ? result : null;
            }
        };
        if (StorageBehavior.interactFluidTank(port, player.inventory, player)) {
            player.updateHeldItem();
        }
        return true;
    }
}
