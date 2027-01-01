package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.ChangeSource;
import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import com.shiver.mmceu.hatch.storage.HybridMultiStorage;
import com.shiver.mmceu.hatch.storage.LongEnergyStorage;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.energy.CapabilityEnergy;
import net.minecraftforge.energy.IEnergyStorage;
import net.minecraftforge.fluids.FluidActionResult;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.FluidUtil;
import net.minecraftforge.fluids.capability.CapabilityFluidHandler;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

public class StorageBehavior<H> implements HatchBehavior {
    public interface NbtCodec<H> {
        void write(H handler, NBTTagCompound tag);

        void read(H handler, NBTTagCompound tag);
    }

    private final ResourceType<?, ?, ?> type;
    private final Supplier<? extends H> factory;
    private final NbtCodec<H> codec;
    private final int mask;
    private final boolean exposeCapability;

    @Nullable
    private final BiConsumer<H, NBTTagCompound> guiStatusWriter;

    private H handler;
    private IItemHandler items;
    private IFluidHandler fluids;
    private IEnergyStorage energy;

    StorageBehavior(@Nullable ResourceType<?, ?, ?> type, Supplier<? extends H> factory, NbtCodec<H> codec, int mask) {
        this(type, factory, codec, mask, true, null);
    }

    StorageBehavior(
            @Nullable ResourceType<?, ?, ?> type,
            Supplier<? extends H> factory,
            NbtCodec<H> codec,
            int mask,
            boolean exposeCapability,
            @Nullable BiConsumer<H, NBTTagCompound> guiStatusWriter) {
        this.exposeCapability = exposeCapability;
        this.guiStatusWriter = guiStatusWriter;
        this.type = type;
        this.factory = Objects.requireNonNull(factory);
        this.codec = Objects.requireNonNull(codec);
        this.mask = mask;
    }

    @Override
    public StorageBehavior<H> newInstance() {
        return new StorageBehavior<>(type, factory, codec, mask, exposeCapability, guiStatusWriter);
    }

    public StorageBehavior<H> internalOnly() {
        return new StorageBehavior<>(type, factory, codec, mask, false, guiStatusWriter);
    }

    public StorageBehavior<H> withGuiStatus(BiConsumer<H, NBTTagCompound> writer) {
        return new StorageBehavior<>(type, factory, codec, mask, exposeCapability, Objects.requireNonNull(writer));
    }

    @Nullable
    public com.shiver.mmceu.hatch.storage.FlatFluidStorage manualTank() {
        return exposeCapability
                        && type == BuiltinResources.FLUID
                        && handler instanceof com.shiver.mmceu.hatch.storage.FlatFluidStorage tank
                ? tank
                : null;
    }

    public H handler() {
        return Objects.requireNonNull(handler, "Storage has not been attached");
    }

    @Override
    public void onAttach(HatchContext ctx) {
        handler = Objects.requireNonNull(factory.get(), "Storage factory returned null");
        if (type != null) {
            type.handlerClass().cast(handler);
        }
        if (handler instanceof HybridMultiStorage) {
            ((HybridMultiStorage) handler).setResourceListener(ctx::notifyContentChanged);
        } else if (handler instanceof ChangeSource) {
            ((ChangeSource) handler).setChangeListener(() -> ctx.notifyContentChanged(mask));
        }
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        H current = handler();
        if (ctx instanceof com.shiver.mmceu.hatch.TileHatch hatch
                && hatch.findStorageHandler(current.getClass()) != current) {
            return;
        }
        if (current instanceof LongEnergyStorage energyStorage) {
            if (!"FE".equals(tag.getString("Unit"))) {
                tag.setLong("Amount", energyStorage.getEnergyLong());
                tag.setLong("Capacity", energyStorage.getCapacityLong());
                tag.setString("Unit", "FE");
            }
        } else if (current instanceof ResourceHandler.Gauge gauge) {
            if (!tag.hasKey("Capacity")) {
                tag.setLong("Amount", gauge.amount());
                tag.setLong("Capacity", gauge.capacity());
                tag.setString("Unit", gauge.unit());
            }
        }
        if (current instanceof FlatFluidStorage tanks) {
            if (!tag.hasKey("TankCount") || !tag.hasKey("Gas0")) {
                tag.setInteger("TankCount", tanks.getTankCount());
            }
            for (int i = 0; i < tanks.getTankCount(); i++) {
                FluidStack fluid = tanks.getTankDirect(i);
                if (fluid != null) {
                    tag.setLong("Capacity" + i, tanks.getTankCapacity(i));
                    tag.setString("Fluid" + i, fluid.getFluid().getName());
                    if (fluid.tag != null) tag.setTag("FluidTag" + i, fluid.tag.copy());
                    tag.setLong("Amount" + i, fluid.amount);
                } else if (!tag.hasKey("Capacity" + i)) {
                    tag.setLong("Capacity" + i, tanks.getTankCapacity(i));
                }
            }
        }
        if (guiStatusWriter != null) {
            guiStatusWriter.accept(current, tag);
        }
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        if (action.type() != HatchGuiAction.Type.TANK_INTERACT || player == null) {
            return false;
        }
        // An assembly handles the specific tank selected in its grid.
        if (ctx.behavior(SelfCycleBehavior.class) != null) return false;
        FlatFluidStorage tanks = manualTank();
        if (tanks == null) {
            return false;
        }
        if (interactFluidTank(tanks, player.inventory, player)) {
            player.updateHeldItem();
        }
        return true;
    }

    public static boolean interactFluidTank(
            IFluidHandler tanks, InventoryPlayer inventory, @Nullable EntityPlayer player) {
        ItemStack carried = inventory.getItemStack();
        if (carried.isEmpty() || FluidUtil.getFluidHandler(carried) == null) {
            return false;
        }
        ItemStack single = carried.copy();
        single.setCount(1);
        FluidActionResult result = FluidUtil.tryEmptyContainer(single, tanks, Integer.MAX_VALUE, player, true);
        if (!result.isSuccess()) {
            result = FluidUtil.tryFillContainer(single, tanks, Integer.MAX_VALUE, player, true);
        }
        if (!result.isSuccess()) {
            return false;
        }
        ItemStack out = result.getResult();
        if (carried.getCount() == 1) {
            inventory.setItemStack(out);
        } else {
            ItemStack remaining = carried.copy();
            remaining.shrink(1);
            inventory.setItemStack(remaining);
            if (!out.isEmpty() && !inventory.addItemStackToInventory(out) && player != null) {
                player.dropItem(out, false);
            }
        }
        return true;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        codec.write(handler(), tag);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        codec.read(handler(), tag);
    }

    @Nullable
    private Object find(ResourceType<?, ?, ?> resource) {
        if (type == resource) {
            return handler;
        }
        if (!(handler instanceof HybridMultiStorage)) {
            return null;
        }
        HybridMultiStorage hybrid = (HybridMultiStorage) handler;
        if (resource == BuiltinResources.ITEM) {
            return hybrid.getItems();
        }
        if (resource == BuiltinResources.FLUID) {
            return hybrid.getFluids();
        }
        if (resource == BuiltinResources.ENERGY) {
            return hybrid.getEnergy();
        }
        return hybrid.get(resource);
    }

    @Override
    public <T> void collectResourceHandlers(HatchContext ctx, ResourceType<?, ?, T> resource, List<T> out) {
        Object found = find(resource);
        if (found != null) {
            out.add(resource.handlerClass().cast(found));
        }
    }

    private <T> T transport(ResourceType<?, ?, T> standard) {
        Class<T> api = standard.handlerClass();
        return api.cast(api.isInstance(handler) ? handler : find(standard));
    }

    @Override
    @Nullable
    public <T> T getCapability(HatchContext ctx, Capability<T> cap, @Nullable EnumFacing side) {
        if (!exposeCapability || cap == null) {
            return null;
        }
        if (cap == CapabilityItemHandler.ITEM_HANDLER_CAPABILITY) {
            if (items == null) {
                IItemHandler storage = transport(BuiltinResources.ITEM);
                if (storage != null) {
                    items = DirectedStorage.items(ctx, storage);
                }
            }
            return CapabilityItemHandler.ITEM_HANDLER_CAPABILITY.cast(items);
        }
        if (cap == CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY) {
            if (fluids == null) {
                IFluidHandler storage = transport(BuiltinResources.FLUID);
                if (storage != null) {
                    fluids = ctx.spec().id().getPath().startsWith("fluid_")
                                    && ctx.spec().id().getNamespace().equals("mmceu")
                            ? storage
                            : DirectedStorage.fluids(ctx, storage);
                }
            }
            return CapabilityFluidHandler.FLUID_HANDLER_CAPABILITY.cast(fluids);
        }
        if (cap == CapabilityEnergy.ENERGY) {
            if (energy == null) {
                IEnergyStorage storage = transport(BuiltinResources.ENERGY);
                if (storage != null) {
                    energy = DirectedStorage.energy(ctx, storage);
                }
            }
            return CapabilityEnergy.ENERGY.cast(energy);
        }
        return null;
    }
}
