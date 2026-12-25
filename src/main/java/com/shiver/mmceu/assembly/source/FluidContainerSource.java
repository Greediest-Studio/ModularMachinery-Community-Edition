package com.shiver.mmceu.assembly.source;

import java.util.function.Function;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandlerItem;
import net.minecraftforge.items.IItemHandlerModifiable;
import net.minecraftforge.items.ItemHandlerHelper;

public final class FluidContainerSource implements MaterialSource {
    private final IItemHandlerModifiable inventory;
    private final Function<ItemStack, IFluidHandlerItem> tanks;

    public FluidContainerSource(IItemHandlerModifiable inventory) {
        this(
                inventory,
                stack -> CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY == null
                        ? null
                        : stack.getCapability(CapabilityFluidHandler.FLUID_HANDLER_ITEM_CAPABILITY, null));
    }

    public FluidContainerSource(IItemHandlerModifiable inventory, Function<ItemStack, IFluidHandlerItem> tanks) {
        this.inventory = inventory;
        this.tanks = tanks;
    }

    @Override
    public int priority() {
        return 50;
    }

    @Override
    public int extractFluid(FluidStack template, int amount, boolean simulate) {
        return convert(template, amount, false, simulate);
    }

    @Override
    public int insertFluid(FluidStack stack, boolean simulate) {
        return convert(stack, stack.amount, true, simulate);
    }

    private int convert(FluidStack fluid, int amount, boolean fill, boolean simulate) {
        ItemStack[] staged = new ItemStack[inventory.getSlots()];
        int done = 0;
        for (int i = 0; i < staged.length && done < amount; i++) {
            ItemStack original = inventory.getStackInSlot(i);
            if (original.isEmpty() || staged[i] != null) {
                continue;
            }
            Item type = original.getItem();
            int remaining = original.getCount();
            while (remaining > 0 && done < amount) {
                int moved;
                ItemStack result;
                Item filled = fluid.getFluid() == FluidRegistry.WATER
                        ? Items.WATER_BUCKET
                        : fluid.getFluid() == FluidRegistry.LAVA ? Items.LAVA_BUCKET : null;
                if (filled != null
                        && (type == Items.BUCKET || type == Items.WATER_BUCKET || type == Items.LAVA_BUCKET)) {
                    if (type != (fill ? Items.BUCKET : filled)
                            || fluid.tag != null
                            || amount - done < Fluid.BUCKET_VOLUME) {
                        break;
                    }
                    moved = Fluid.BUCKET_VOLUME;
                    result = new ItemStack(fill ? filled : Items.BUCKET);
                    if (original.hasTagCompound()) {
                        result.setTagCompound(original.getTagCompound().copy());
                    }
                } else {
                    IFluidHandlerItem tank = tanks.apply(ItemHandlerHelper.copyStackWithSize(original, 1));
                    if (tank == null) {
                        break;
                    }
                    FluidStack request = new FluidStack(fluid, amount - done);
                    if (fill) {
                        moved = tank.fill(request, !simulate);
                    } else {
                        FluidStack drained = tank.drain(request, !simulate);
                        if (!fluid.isFluidEqual(drained)) {
                            break;
                        }
                        moved = drained.amount;
                    }
                    if (moved <= 0 || moved > amount - done) {
                        break;
                    }
                    if (simulate && remaining > 1) {
                        int slot = freeSlot(staged, i);
                        if (slot < 0) {
                            break;
                        }
                        staged[slot] = ItemHandlerHelper.copyStackWithSize(original, 1);
                        done += moved;
                        remaining--;
                        continue;
                    }
                    result = tank.getContainer();
                }
                if (remaining == 1) {
                    staged[i] = result;
                } else {
                    if (!result.isEmpty() && !reserve(staged, i, result)) {
                        break;
                    }
                    staged[i] = ItemHandlerHelper.copyStackWithSize(original, remaining - 1);
                }
                remaining--;
                done += moved;
            }
        }
        if (!simulate) {
            for (int i = 0; i < staged.length; i++) {
                if (staged[i] != null) {
                    inventory.setStackInSlot(i, staged[i]);
                }
            }
        }
        return done;
    }

    private int freeSlot(ItemStack[] staged, int source) {
        for (int i = 0; i < staged.length; i++) {
            if (i != source && staged[i] == null && inventory.getStackInSlot(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    private boolean reserve(ItemStack[] staged, int source, ItemStack result) {
        for (int i = 0; i < staged.length; i++) {
            if (i == source) {
                continue;
            }
            ItemStack present = staged[i] == null ? inventory.getStackInSlot(i) : staged[i];
            if (!present.isEmpty() && !ItemHandlerHelper.canItemStacksStack(present, result)) {
                continue;
            }
            int count = result.getCount() + present.getCount();
            if (count > Math.min(inventory.getSlotLimit(i), result.getMaxStackSize())) {
                continue;
            }
            if (staged[i] == null && !inventory.insertItem(i, result, true).isEmpty()) {
                continue;
            }
            staged[i] = ItemHandlerHelper.copyStackWithSize(result, count);
            return true;
        }
        return false;
    }
}
