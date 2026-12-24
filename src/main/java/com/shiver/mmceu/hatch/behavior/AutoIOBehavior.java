package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.IFluidTankProperties;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemHandlerHelper;

import java.util.ArrayList;
import java.util.List;

/** Server-side automation. Move at most one batch per resource per interval across loaded neighbors. */
public final class AutoIOBehavior implements HatchBehavior {
    private final int interval;
    private final HatchRole direction;
    private final List<IItemHandler> items = new ArrayList<>();
    private final List<IFluidHandler> fluids = new ArrayList<>();
    private final List<IEnergyStorage> energies = new ArrayList<>();
    private boolean ready;

    public AutoIOBehavior(int interval) { this(interval, null); }

    private AutoIOBehavior(int interval, HatchRole direction) {
        if (interval < 1) throw new IllegalArgumentException("Invalid autoIOInterval");
        this.interval = interval;
        this.direction = direction;
    }

    public static AutoIOBehavior pullFromNeighbors(int n) { return new AutoIOBehavior(n, HatchRole.INPUT); }
    public static AutoIOBehavior pushToNeighbors(int n) { return new AutoIOBehavior(n, HatchRole.OUTPUT); }
    @Override public AutoIOBehavior newInstance() { return new AutoIOBehavior(interval, direction); }
    @Override public boolean requiresTick() { return true; }
    public int interval() { return interval; }

    /** Use the declared Forge transport while keeping the recipe key of the custom resource. */
    private <H> void collectCustom(HatchContext ctx, ResourceType<?, ?, H> type) {
        if (type == BuiltinResources.ITEM || type == BuiltinResources.FLUID || type == BuiltinResources.ENERGY) return;
        List<H> handlers = new ArrayList<>();
        ctx.collectResourceHandlers(type, handlers);
        for (H handler : handlers) {
            if (handler instanceof IItemHandler) items.add((IItemHandler) handler);
            if (handler instanceof IFluidHandler) fluids.add((IFluidHandler) handler);
            if (handler instanceof IEnergyStorage) energies.add((IEnergyStorage) handler);
        }
    }

    @Override
    public void onUnload(HatchContext ctx) {
        items.clear();
        fluids.clear();
        energies.clear();
        ready = false;
    }

    @Override
    public void onTick(HatchContext ctx) {
        if ((ctx.world() != null && ctx.world().isRemote) || ctx.currentTick() % interval != 0) return;
        HatchRole role = direction == null ? ctx.ioRole() : direction;
        if (role != HatchRole.INPUT && role != HatchRole.OUTPUT) return;
        RedstoneBehavior gate = ctx.behavior(RedstoneBehavior.class);
        if (gate != null && !gate.tryActivate()) return;
        if (!ready) {
            ctx.collectResourceHandlers(BuiltinResources.ITEM, items);
            ctx.collectResourceHandlers(BuiltinResources.FLUID, fluids);
            ctx.collectResourceHandlers(BuiltinResources.ENERGY, energies);
            for (ResourceType<?, ?, ?> type : ctx.spec().resources()) collectCustom(ctx, type);
            ready = true;
        }
        boolean pull = role == HatchRole.INPUT;
        boolean itemDone = items.isEmpty(), fluidDone = fluids.isEmpty(), energyDone = energies.isEmpty();
        for (EnumFacing side : EnumFacing.VALUES) {
            if (itemDone && fluidDone && energyDone) break;
            ICapabilityProvider neighbor = ctx.neighbor(side);
            if (neighbor == null || neighbor == ctx) continue;
            EnumFacing face = side.getOpposite();
            if (!itemDone && CapabilityItemHandler.ITEM_HANDLER_CAPABILITY != null) {
                IItemHandler other = neighbor.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, face);
                for (int i = 0; other != null && !itemDone && i < items.size(); i++) {
                    IItemHandler local = items.get(i);
                    itemDone = pull ? moveItems(other, local, ctx, true) : moveItems(local, other, ctx, false);
                }
            }
            if (!fluidDone && CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY != null) {
                IFluidHandler other = neighbor.getCapability(CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY, face);
                for (int i = 0; other != null && !fluidDone && i < fluids.size(); i++) {
                    IFluidHandler local = fluids.get(i);
                    fluidDone = pull ? moveFluid(other, local) : moveFluid(local, other);
                }
            }
            if (!energyDone && CapabilityEnergy.ENERGY != null) {
                IEnergyStorage other = neighbor.getCapability(CapabilityEnergy.ENERGY, face);
                for (int i = 0; other != null && !energyDone && i < energies.size(); i++) {
                    IEnergyStorage local = energies.get(i);
                    energyDone = pull ? moveEnergy(other, local) : moveEnergy(local, other);
                }
            }
        }
    }

    private static boolean moveItems(IItemHandler from, IItemHandler to, HatchContext ctx, boolean pull) {
        if (from == to) return false;
        for (int i = 0; i < from.getSlots(); i++) {
            ItemStack offer = from.extractItem(i, 64, true);
            if (offer.isEmpty()) continue;
            if (!pull) offer.setCount(Math.min(offer.getCount(), ctx.filterLimit(i, offer)));
            if (offer.isEmpty()) continue;
            int count = offer.getCount() - insert(to, offer, true, ctx, pull).getCount();
            if (count <= 0) continue;
            ItemStack taken = from.extractItem(i, count, false);
            if (taken.isEmpty()) continue;
            ItemStack rest = insert(to, taken, false, ctx, pull);
            if (!rest.isEmpty() && !from.insertItem(i, rest, false).isEmpty()) {
                throw new IllegalStateException("Item handler refused IO remainder");
            }
            return taken.getCount() > rest.getCount();
        }
        return false;
    }

    private static ItemStack insert(IItemHandler to, ItemStack offer, boolean simulate, HatchContext ctx, boolean pull) {
        if (!pull) return ItemHandlerHelper.insertItem(to, offer, simulate);
        ItemStack remaining = offer;
        for (int i = 0; i < to.getSlots() && !remaining.isEmpty(); i++) {
            int target = ctx.filterLimit(i, remaining);
            if (target == Integer.MAX_VALUE) {
                remaining = to.insertItem(i, remaining, simulate);
            } else if (target > 0) {
                int amount = Math.min(remaining.getCount(), target - to.getStackInSlot(i).getCount());
                if (amount <= 0) continue;
                ItemStack part = ItemHandlerHelper.copyStackWithSize(remaining, amount);
                int inserted = amount - to.insertItem(i, part, simulate).getCount();
                remaining = ItemHandlerHelper.copyStackWithSize(remaining, remaining.getCount() - inserted);
            }
        }
        return remaining;
    }

    private static boolean moveFluid(IFluidHandler from, IFluidHandler to) {
        if (from == to) return false;
        for (IFluidTankProperties tank : from.getTankProperties()) {
            FluidStack candidate = tank.getContents();
            if (candidate == null) continue;
            candidate.amount = Math.min(candidate.amount, 1000);
            FluidStack offer = from.drain(candidate, false);
            if (offer == null) continue;
            int count = to.fill(offer, false);
            if (count <= 0) continue;
            FluidStack taken = from.drain(new FluidStack(offer, count), true);
            if (taken == null) continue;
            int moved = to.fill(taken, true);
            int rest = taken.amount - moved;
            if (rest > 0 && from.fill(new FluidStack(taken, rest), true) != rest) {
                throw new IllegalStateException("Fluid handler refused IO remainder");
            }
            return moved > 0;
        }
        return false;
    }

    private static boolean moveEnergy(IEnergyStorage from, IEnergyStorage to) {
        if (from == to || !from.canExtract() || !to.canReceive()) return false;
        int count = to.receiveEnergy(from.extractEnergy(Integer.MAX_VALUE, true), true);
        if (count <= 0) return false;
        int taken = from.extractEnergy(count, false);
        int moved = to.receiveEnergy(taken, false);
        int rest = taken - moved;
        if (rest > 0 && from.receiveEnergy(rest, false) != rest) {
            throw new IllegalStateException("Energy handler refused IO remainder");
        }
        return moved > 0;
    }
}
