package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.FlatItemStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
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

public final class AutoIOBehavior implements HatchBehavior {
    @FunctionalInterface
    public interface EnergyPushHook {
        long push(LongEnergyStorage local, ICapabilityProvider neighbor, EnumFacing face);
    }

    private enum PushMode {
        FIXED,
        CONFIGURED_ITEM,
        CONFIGURED_ENERGY
    }

    private static final CopyOnWriteArrayList<EnergyPushHook> ENERGY_PUSH_HOOKS = new CopyOnWriteArrayList<>();

    private static final CopyOnWriteArrayList<EnergyPushHook> FALLBACK_PUSH_HOOKS = new CopyOnWriteArrayList<>();

    public static void registerFallbackEnergyPushHook(EnergyPushHook hook) {
        FALLBACK_PUSH_HOOKS.addIfAbsent(Objects.requireNonNull(hook));
    }

    public static void registerEnergyPushHook(EnergyPushHook hook) {
        Objects.requireNonNull(hook);
        if (!ENERGY_PUSH_HOOKS.contains(hook)) {
            ENERGY_PUSH_HOOKS.add(hook);
        }
    }

    public static void unregisterEnergyPushHook(EnergyPushHook hook) {
        ENERGY_PUSH_HOOKS.remove(hook);
        FALLBACK_PUSH_HOOKS.remove(hook);
    }

    private final int interval;
    private final HatchRole direction;
    private final PushMode mode;
    private final List<IItemHandler> items = new ArrayList<>();
    private final List<IFluidHandler> fluids = new ArrayList<>();
    private final List<IEnergyStorage> energies = new ArrayList<>();
    private boolean ready;
    private long cachedEmptyItemRev = Long.MIN_VALUE;
    private boolean cachedEmptyItem;

    public AutoIOBehavior(int interval) {
        this(interval, null, PushMode.FIXED);
    }

    private AutoIOBehavior(int interval, HatchRole direction, PushMode mode) {
        if (interval < 1) {
            throw new IllegalArgumentException("Invalid autoIOInterval");
        }
        this.interval = interval;
        this.direction = direction;
        this.mode = mode;
    }

    public static AutoIOBehavior pullFromNeighbors(int n) {
        return new AutoIOBehavior(n, HatchRole.INPUT, PushMode.FIXED);
    }

    public static AutoIOBehavior pushToNeighbors(int n) {
        return new AutoIOBehavior(n, HatchRole.OUTPUT, PushMode.FIXED);
    }

    private long lastTransferRevision = Long.MIN_VALUE;
    private int delay = 60;

    public static AutoIOBehavior configuredItemPull() {
        return new AutoIOBehavior(5, HatchRole.INPUT, PushMode.CONFIGURED_ITEM);
    }

    public static AutoIOBehavior configuredItemPush() {
        return new AutoIOBehavior(10, HatchRole.OUTPUT, PushMode.CONFIGURED_ITEM);
    }

    public static AutoIOBehavior configuredEnergyPush() {
        return new AutoIOBehavior(1, HatchRole.OUTPUT, PushMode.CONFIGURED_ENERGY);
    }

    @Override
    public AutoIOBehavior newInstance() {
        return new AutoIOBehavior(interval, direction, mode);
    }

    @Override
    public boolean requiresTick() {
        return true;
    }

    public int interval() {
        if (mode == PushMode.CONFIGURED_ITEM) {
            return delay;
        }
        if (mode == PushMode.CONFIGURED_ENERGY) {
            return Math.max(1, MMCEUConfig.current.server.energyOutputPushInterval);
        }
        return interval;
    }

    private <H> void collectCustom(HatchContext ctx, ResourceType<?, ?, H> type) {
        if (type == BuiltinResources.ITEM || type == BuiltinResources.FLUID || type == BuiltinResources.ENERGY) {
            return;
        }
        List<H> handlers = new ArrayList<>();
        ctx.collectResourceHandlers(type, handlers);
        for (H handler : handlers) {
            if (handler instanceof IItemHandler) {
                items.add((IItemHandler) handler);
            }
            if (handler instanceof IFluidHandler) {
                fluids.add((IFluidHandler) handler);
            }
            if (handler instanceof IEnergyStorage) {
                energies.add((IEnergyStorage) handler);
            }
        }
    }

    @Override
    public void onUnload(HatchContext ctx) {
        items.clear();
        fluids.clear();
        energies.clear();
        ready = false;
        cachedEmptyItemRev = Long.MIN_VALUE;
        cachedEmptyItem = false;
    }

    private boolean allItemsEmpty() {
        if (items.size() == 1 && items.get(0) instanceof FlatItemStorage flat) {
            long rev = flat.getRevision();
            if (rev == cachedEmptyItemRev) {
                return cachedEmptyItem;
            }
            boolean empty = true;
            for (int i = 0; i < flat.getSlots(); i++) {
                if (!flat.getSlotDirect(i).isEmpty()) {
                    empty = false;
                    break;
                }
            }
            cachedEmptyItemRev = rev;
            cachedEmptyItem = empty;
            return empty;
        }
        for (int h = 0; h < items.size(); h++) {
            IItemHandler inv = items.get(h);
            for (int i = 0; i < inv.getSlots(); i++) {
                if (!inv.getStackInSlot(i).isEmpty()) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean allFluidsEmpty() {
        for (int h = 0; h < fluids.size(); h++) {
            IFluidHandler fh = fluids.get(h);
            if (fh instanceof FlatFluidStorage flat) {
                for (int i = 0; i < flat.getTankCount(); i++) {
                    if (flat.getTankDirect(i) != null) {
                        return false;
                    }
                }
            } else {
                for (IFluidTankProperties p : fh.getTankProperties()) {
                    FluidStack s = p.getContents();
                    if (s != null && s.amount > 0) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private boolean allEnergiesEmpty() {
        for (int h = 0; h < energies.size(); h++) {
            IEnergyStorage es = energies.get(h);
            if (es instanceof LongEnergyStorage les) {
                if (les.getEnergyLong() > 0L) {
                    return false;
                }
            } else if (es.getEnergyStored() > 0) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onTick(HatchContext ctx) {
        if (ctx.world() != null && ctx.world().isRemote) {
            return;
        }
        if (mode != PushMode.FIXED
                && direction == HatchRole.OUTPUT
                && !MMCEUConfig.current.server.outputHatchAutoPush) {
            return;
        }
        int step = interval();
        if (mode == PushMode.CONFIGURED_ITEM
                ? ready
                        && ctx.currentTick() % step != 0
                        && !(items.size() == 1
                                && items.get(0) instanceof FlatItemStorage flat
                                && flat.getRevision() != lastTransferRevision)
                : ctx.currentTick() % step != 0) {
            return;
        }
        HatchRole role = direction == null ? ctx.ioRole() : direction;
        if (role != HatchRole.INPUT && role != HatchRole.OUTPUT) {
            return;
        }
        RedstoneBehavior gate = ctx.behavior(RedstoneBehavior.class);
        if (gate != null && !gate.tryActivate()) {
            return;
        }
        if (!ready) {
            ctx.collectResourceHandlers(BuiltinResources.ITEM, items);
            ctx.collectResourceHandlers(BuiltinResources.FLUID, fluids);
            ctx.collectResourceHandlers(BuiltinResources.ENERGY, energies);
            for (ResourceType<?, ?, ?> type : ctx.spec().resources()) {
                collectCustom(ctx, type);
            }
            ready = true;
        }
        boolean pull = role == HatchRole.INPUT;
        if (mode == PushMode.CONFIGURED_ITEM) {
            if (pull || !allItemsEmpty()) {
                for (EnumFacing side : EnumFacing.VALUES) {
                    ICapabilityProvider neighbor = ctx.neighbor(side);
                    if (neighbor == null || neighbor == ctx || CapabilityItemHandler.ITEM_HANDLER_CAPABILITY == null)
                        continue;
                    if (neighbor instanceof com.shiver.mmceu.hatch.TileHatch hatch) {
                        String path = hatch.spec().id().getPath();
                        if (path.startsWith("item_")
                                || path.startsWith("me_item")
                                || path.contains("pattern_provider")
                                || path.contains("upgrade_bus")) continue;
                    }
                    IItemHandler other =
                            neighbor.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY, side.getOpposite());
                    if (other == null) continue;
                    boolean moved = false;
                    for (IItemHandler local : items) moved |= moveSlots(local, other, ctx, pull);
                    delay = Math.max(5, Math.min(60, delay + (moved ? -5 : 5)));
                }
            }
            if (items.size() == 1 && items.get(0) instanceof FlatItemStorage flat)
                lastTransferRevision = flat.getRevision();
            return;
        }
        boolean itemDone = items.isEmpty() || (!pull && allItemsEmpty());
        boolean fluidDone = fluids.isEmpty() || (!pull && allFluidsEmpty());
        boolean energyDone = energies.isEmpty() || (!pull && allEnergiesEmpty());
        if (itemDone && fluidDone && energyDone) {
            return;
        }

        if (!pull && !energyDone) {
            for (int i = 0; i < energies.size(); i++) {
                if (energies.get(i) instanceof LongEnergyStorage storage) {
                    storage.beginPush();
                }
            }
            try {
                transfer(ctx, false, itemDone, fluidDone, false);
            } finally {
                for (int i = 0; i < energies.size(); i++) {
                    if (energies.get(i) instanceof LongEnergyStorage storage) {
                        storage.endPush();
                    }
                }
            }
        } else {
            transfer(ctx, pull, itemDone, fluidDone, energyDone);
        }
    }

    private void transfer(HatchContext ctx, boolean pull, boolean itemDone, boolean fluidDone, boolean energyDone) {
        for (EnumFacing side : EnumFacing.VALUES) {
            if (itemDone && fluidDone && energyDone) {
                break;
            }
            ICapabilityProvider neighbor = ctx.neighbor(side);
            if (neighbor == null || neighbor == ctx) {
                continue;
            }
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
            if (!energyDone) {
                for (int i = 0; !energyDone && i < energies.size(); i++) {
                    IEnergyStorage local = energies.get(i);
                    if (!pull && local instanceof LongEnergyStorage buffer && buffer.maxExtractLong() == 0) {
                        continue;
                    }
                    boolean moved = false;
                    if (!pull && local instanceof LongEnergyStorage storage) {
                        moved = push(ENERGY_PUSH_HOOKS, storage, neighbor, face);
                    }
                    if (!moved && CapabilityEnergy.ENERGY != null && (pull || local.getEnergyStored() > 0)) {
                        IEnergyStorage other = neighbor.getCapability(CapabilityEnergy.ENERGY, face);
                        if (other != null) {
                            moved = pull ? moveEnergy(other, local) : moveEnergy(local, other);
                        }
                    }
                    if (!moved && !pull && local instanceof LongEnergyStorage storage) {
                        moved = push(FALLBACK_PUSH_HOOKS, storage, neighbor, face);
                    }
                    if (moved) {
                        if (mode == PushMode.CONFIGURED_ENERGY) {
                            energyDone = allEnergiesEmpty();
                        } else {
                            energyDone = true;
                        }
                    }
                }
            }
        }
    }

    private static boolean push(
            List<EnergyPushHook> hooks, LongEnergyStorage local, ICapabilityProvider neighbor, EnumFacing face) {
        for (int i = 0; i < hooks.size() && local.getEnergyLong() > 0; i++) {
            if (hooks.get(i).push(local, neighbor, face) > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean moveSlots(IItemHandler local, IItemHandler external, HatchContext ctx, boolean pull) {
        if (local == external) return false;
        boolean moved = false;
        for (int outer = 0; outer < external.getSlots(); outer++) {
            for (int inner = 0; inner < local.getSlots(); inner++) {
                IItemHandler from = pull ? external : local, to = pull ? local : external;
                int source = pull ? outer : inner, target = pull ? inner : outer;
                ItemStack stored = from.getStackInSlot(source);
                if (stored.isEmpty()) {
                    if (pull) break;
                    continue;
                }
                int limit = ctx.filterLimit(inner, stored);
                if (pull && limit != Integer.MAX_VALUE)
                    limit -= local.getStackInSlot(inner).getCount();
                if (limit <= 0) continue;
                ItemStack offer = from.extractItem(source, Math.min(limit, stored.getMaxStackSize()), true);
                if (offer.isEmpty()) continue;
                int count =
                        offer.getCount() - to.insertItem(target, offer, true).getCount();
                if (count <= 0) {
                    if (!pull && external.getStackInSlot(outer).isEmpty()) break;
                    continue;
                }
                ItemStack taken = from.extractItem(source, count, false);
                if (taken.isEmpty()) continue;
                ItemStack rest = to.insertItem(target, taken, false);
                moved |= rest.getCount() < taken.getCount();
                if (!rest.isEmpty() && !from.insertItem(source, rest, false).isEmpty())
                    throw new IllegalStateException("Item handler refused IO remainder");
                if (!pull && from.getStackInSlot(source).isEmpty()) break;
            }
        }
        return moved;
    }

    private static boolean moveItems(IItemHandler from, IItemHandler to, HatchContext ctx, boolean pull) {
        if (from == to) {
            return false;
        }
        for (int i = 0; i < from.getSlots(); i++) {
            ItemStack offer = from.extractItem(i, 64, true);
            if (offer.isEmpty()) {
                continue;
            }
            if (!pull) {
                offer.setCount(Math.min(offer.getCount(), ctx.filterLimit(i, offer)));
            }
            if (offer.isEmpty()) {
                continue;
            }
            int count = offer.getCount() - insert(to, offer, true, ctx, pull).getCount();
            if (count <= 0) {
                continue;
            }
            ItemStack taken = from.extractItem(i, count, false);
            if (taken.isEmpty()) {
                continue;
            }
            ItemStack rest = insert(to, taken, false, ctx, pull);
            if (!rest.isEmpty() && !from.insertItem(i, rest, false).isEmpty()) {
                throw new IllegalStateException("Item handler refused IO remainder");
            }
            return taken.getCount() > rest.getCount();
        }
        return false;
    }

    private static ItemStack insert(
            IItemHandler to, ItemStack offer, boolean simulate, HatchContext ctx, boolean pull) {
        if (!pull) {
            return ItemHandlerHelper.insertItem(to, offer, simulate);
        }
        ItemStack remaining = offer;
        for (int i = 0; i < to.getSlots() && !remaining.isEmpty(); i++) {
            int target = ctx.filterLimit(i, remaining);
            if (target == Integer.MAX_VALUE) {
                remaining = to.insertItem(i, remaining, simulate);
            } else if (target > 0) {
                int amount = Math.min(
                        remaining.getCount(), target - to.getStackInSlot(i).getCount());
                if (amount <= 0) {
                    continue;
                }
                ItemStack part = ItemHandlerHelper.copyStackWithSize(remaining, amount);
                int inserted = amount - to.insertItem(i, part, simulate).getCount();
                remaining = ItemHandlerHelper.copyStackWithSize(remaining, remaining.getCount() - inserted);
            }
        }
        return remaining;
    }

    private static boolean moveFluid(IFluidHandler from, IFluidHandler to) {
        if (from == to) {
            return false;
        }
        for (IFluidTankProperties tank : from.getTankProperties()) {
            FluidStack candidate = tank.getContents();
            if (candidate == null) {
                continue;
            }
            candidate.amount = Math.min(candidate.amount, 1000);
            FluidStack offer = from.drain(candidate, false);
            if (offer == null) {
                continue;
            }
            int count = to.fill(offer, false);
            if (count <= 0) {
                continue;
            }
            FluidStack taken = from.drain(new FluidStack(offer, count), true);
            if (taken == null) {
                continue;
            }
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
        if (from == to || !from.canExtract() || !to.canReceive()) {
            return false;
        }
        int count = to.receiveEnergy(from.extractEnergy(Integer.MAX_VALUE, true), true);
        if (count <= 0) {
            return false;
        }
        int taken = from.extractEnergy(count, false);
        int moved = to.receiveEnergy(taken, false);
        int rest = taken - moved;
        if (rest > 0 && from.receiveEnergy(rest, false) != rest) {
            throw new IllegalStateException("Energy handler refused IO remainder");
        }
        return moved > 0;
    }
}
