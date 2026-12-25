package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchRole;
import net.minecraft.item.ItemStack;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.IItemHandler;

final class DirectedStorage {
    private DirectedStorage() {}

    static IItemHandler items(HatchContext ctx, IItemHandler storage) {
        return new IItemHandler() {
            @Override
            public int getSlots() {
                return storage.getSlots();
            }

            @Override
            public int getSlotLimit(int slot) {
                return storage.getSlotLimit(slot);
            }

            @Override
            public ItemStack getStackInSlot(int slot) {
                return storage.getStackInSlot(slot);
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return ctx.ioRole() != HatchRole.OUTPUT && storage.isItemValid(slot, stack);
            }

            @Override
            public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return ctx.ioRole() == HatchRole.OUTPUT ? stack : storage.insertItem(slot, stack, simulate);
            }

            @Override
            public ItemStack extractItem(int slot, int amount, boolean simulate) {
                return ctx.ioRole() == HatchRole.INPUT ? ItemStack.EMPTY : storage.extractItem(slot, amount, simulate);
            }
        };
    }

    static IFluidHandler fluids(HatchContext ctx, IFluidHandler storage) {
        return new IFluidHandler() {
            @Override
            public IFluidTankProperties[] getTankProperties() {
                IFluidTankProperties[] tanks = storage.getTankProperties();
                IFluidTankProperties[] result = new IFluidTankProperties[tanks.length];
                for (int i = 0; i < tanks.length; i++) {
                    IFluidTankProperties tank = tanks[i];
                    result[i] = new IFluidTankProperties() {
                        @Override
                        public FluidStack getContents() {
                            return tank.getContents();
                        }

                        @Override
                        public int getCapacity() {
                            return tank.getCapacity();
                        }

                        @Override
                        public boolean canFill() {
                            return ctx.ioRole() != HatchRole.OUTPUT && tank.canFill();
                        }

                        @Override
                        public boolean canDrain() {
                            return ctx.ioRole() != HatchRole.INPUT && tank.canDrain();
                        }

                        @Override
                        public boolean canFillFluidType(FluidStack fluid) {
                            return canFill() && tank.canFillFluidType(fluid);
                        }

                        @Override
                        public boolean canDrainFluidType(FluidStack fluid) {
                            return canDrain() && tank.canDrainFluidType(fluid);
                        }
                    };
                }
                return result;
            }

            @Override
            public int fill(FluidStack fluid, boolean execute) {
                return ctx.ioRole() == HatchRole.OUTPUT ? 0 : storage.fill(fluid, execute);
            }

            @Override
            public FluidStack drain(FluidStack fluid, boolean execute) {
                return ctx.ioRole() == HatchRole.INPUT ? null : storage.drain(fluid, execute);
            }

            @Override
            public FluidStack drain(int amount, boolean execute) {
                return ctx.ioRole() == HatchRole.INPUT ? null : storage.drain(amount, execute);
            }
        };
    }

    static IEnergyStorage energy(HatchContext ctx, IEnergyStorage storage) {
        return new IEnergyStorage() {
            @Override
            public int getEnergyStored() {
                return storage.getEnergyStored();
            }

            @Override
            public int getMaxEnergyStored() {
                return storage.getMaxEnergyStored();
            }

            @Override
            public boolean canReceive() {
                return ctx.ioRole() != HatchRole.OUTPUT && storage.canReceive();
            }

            @Override
            public boolean canExtract() {
                return ctx.ioRole() != HatchRole.INPUT && storage.canExtract();
            }

            @Override
            public int receiveEnergy(int amount, boolean simulate) {
                return canReceive() ? storage.receiveEnergy(amount, simulate) : 0;
            }

            @Override
            public int extractEnergy(int amount, boolean simulate) {
                return canExtract() ? storage.extractEnergy(amount, simulate) : 0;
            }
        };
    }
}
