package com.shiver.mmceu.compat.magic.tile;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.compat.magic.ThaumcraftPlugin;
import com.shiver.mmceu.hatch.TileHatchTickable;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IAspectContainer;
import thaumcraft.api.aspects.IEssentiaTransport;

public final class TileAspectHatch extends TileHatchTickable implements IAspectContainer, IEssentiaTransport {
    private Aspect aspectFilter;
    private boolean blocked;

    public boolean isBlocked() {
        return blocked;
    }

    public void attachBrace() {
        blocked = true;
        notifyContentChanged(ResourceMask.CONTROL);
    }

    private int labelFacing = -1;
    private String lastSyncedPrimary = "";
    private int lastSyncedAmount;

    public TileAspectHatch() {}

    public TileAspectHatch(HatchSpec spec) {
        super(spec);
    }

    @Nullable
    public AspectList aspectList() {
        return findStorageHandler(AspectList.class);
    }

    @Override
    public AspectList getAspects() {
        AspectList tank = aspectList();
        return tank == null ? new AspectList() : tank.copy();
    }

    @Override
    public void setAspects(AspectList contents) {
        AspectList tank = aspectList();
        if (tank == null) {
            return;
        }
        AspectList next = new AspectList();
        int room = capacity();
        if (contents != null) {
            for (Aspect aspect : contents.getAspects()) {
                if (aspect == null || room == 0) {
                    continue;
                }
                int n = Math.min(room, contents.getAmount(aspect));
                if (n > 0) {
                    next.add(aspect, n);
                    room -= n;
                }
            }
        }
        if (tank.aspects.equals(next.aspects)) {
            return;
        }
        tank.aspects.clear();
        tank.aspects.putAll(next.aspects);
        notifyContentChanged(ResourceMask.CUSTOM);
    }

    @Override
    public boolean isConnectable(EnumFacing side) {
        return true;
    }

    @Override
    public boolean canInputFrom(EnumFacing side) {
        return ioRole() != HatchRole.OUTPUT;
    }

    @Override
    public boolean canOutputTo(EnumFacing side) {
        return ioRole() != HatchRole.INPUT;
    }

    @Override
    public void setSuction(Aspect aspect, int amount) {}

    @Override
    public Aspect getSuctionType(EnumFacing side) {
        return aspectFilter != null ? aspectFilter : getEssentiaType(side);
    }

    @Override
    public int getMinimumSuction() {
        return 0;
    }

    @Override
    public int getSuctionAmount(EnumFacing side) {
        return canInputFrom(side) && room() > 0 ? (aspectFilter == null ? 32 : 64) : 0;
    }

    private int capacity() {
        ResourceHandler.Gauge gauge = findStorageHandler(ResourceHandler.Gauge.class);
        return gauge != null
                ? (int) Math.min(Integer.MAX_VALUE, Math.max(1L, gauge.capacity()))
                : ThaumcraftPlugin.defaultCapacity();
    }

    public int room() {
        AspectList tank = aspectList();
        return tank == null ? 0 : Math.max(0, capacity() - tank.visSize());
    }

    @Override
    public boolean doesContainerAccept(Aspect aspect) {
        return aspect != null && (aspectFilter == null || aspectFilter == aspect) && canInputFrom(null) && room() > 0;
    }

    @Override
    public int addToContainer(Aspect aspect, int amount) {
        return Math.max(0, amount) - addEssentia(aspect, amount, null);
    }

    @Override
    public int addEssentia(Aspect aspect, int amount, EnumFacing side) {
        if (amount <= 0 || !doesContainerAccept(aspect)) {
            return 0;
        }
        int moved = Math.min(amount, room());
        if (moved > 0) {
            aspectList().add(aspect, moved);
        }
        return moved;
    }

    @Override
    public int containerContains(Aspect aspect) {
        AspectList tank = aspectList();
        return tank == null || aspect == null ? 0 : tank.getAmount(aspect);
    }

    @Override
    public boolean doesContainerContainAmount(Aspect aspect, int amount) {
        return aspect != null && amount >= 0 && containerContains(aspect) >= amount;
    }

    @Override
    public boolean doesContainerContain(AspectList request) {
        if (request == null) {
            return false;
        }
        for (Aspect aspect : request.aspects.keySet()) {
            if (!doesContainerContainAmount(aspect, request.getAmount(aspect))) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean takeFromContainer(Aspect aspect, int amount) {
        return canOutputTo(null)
                && amount > 0
                && doesContainerContainAmount(aspect, amount)
                && aspectList().reduce(aspect, amount);
    }

    @Override
    public boolean takeFromContainer(AspectList request) {
        if (!canOutputTo(null) || !doesContainerContain(request)) {
            return false;
        }
        AspectList tank = aspectList();
        batchChanges(() -> {
            for (Aspect aspect : request.getAspects()) {
                if (aspect != null && request.getAmount(aspect) > 0) {
                    tank.reduce(aspect, request.getAmount(aspect));
                }
            }
        });
        return true;
    }

    @Override
    public int takeEssentia(Aspect aspect, int amount, EnumFacing side) {
        if (amount <= 0 || !canOutputTo(side)) {
            return 0;
        }
        int moved = Math.min(amount, containerContains(aspect));
        return moved > 0 && aspectList().reduce(aspect, moved) ? moved : 0;
    }

    @Override
    public Aspect getEssentiaType(EnumFacing side) {
        AspectList tank = aspectList();
        if (tank == null || tank.size() == 0) {
            return null;
        }
        Aspect[] sorted = tank.getAspectsSortedByAmount();
        return sorted.length == 0 || containerContains(sorted[0]) <= 0 ? null : sorted[0];
    }

    @Override
    public int getEssentiaAmount(EnumFacing side) {
        return containerContains(getEssentiaType(side));
    }

    public boolean hasLabel() {
        return aspectFilter != null;
    }

    public boolean isLabelFace(@Nullable EnumFacing side) {
        return side != null && side.getIndex() == labelFacing;
    }

    public void setLabel(@Nullable Aspect aspect, EnumFacing side) {
        if (!side.getAxis().isHorizontal()) {
            return;
        }
        aspectFilter = aspect;
        labelFacing = aspect == null ? -1 : side.getIndex();
        notifyContentChanged(ResourceMask.CONTROL);
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setBoolean("blocked", blocked);
        tag.setString("aspectFilter", aspectFilter == null ? "" : aspectFilter.getTag());
        tag.setInteger("labelFacing", labelFacing);
        return tag;
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        blocked = tag.getBoolean("blocked");
        int face = tag.getInteger("labelFacing");
        aspectFilter = face >= 2 && face < 6 ? Aspect.getAspect(tag.getString("aspectFilter")) : null;
        labelFacing = aspectFilter == null ? -1 : face;
    }

    @Override
    public void notifyContentChanged(int mask) {
        super.notifyContentChanged(mask);
        if (world == null || world.isRemote || pos == null) {
            return;
        }
        AspectList tank = aspectList();
        if (tank == null) {
            return;
        }
        Aspect primary = getEssentiaType(null);
        String current = primary == null ? "" : primary.getTag();
        int amount = tank.visSize();
        if ((mask & ResourceMask.CONTROL) != 0 || !current.equals(lastSyncedPrimary) || amount != lastSyncedAmount) {
            lastSyncedAmount = amount;
            lastSyncedPrimary = current;
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 2);
        }
    }
}
