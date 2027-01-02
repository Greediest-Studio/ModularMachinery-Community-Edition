package com.shiver.mmceu.compat.magic.thaumcraft;

import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.api.resource.ResourceHandler;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.TileHatchTickable;
import javax.annotation.Nullable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import thaumcraft.api.aspects.Aspect;
import thaumcraft.api.aspects.AspectList;
import thaumcraft.api.aspects.IAspectContainer;
import thaumcraft.api.aspects.IEssentiaTransport;
import thaumcraft.api.aura.AuraHelper;

public final class TileAspectHatch extends TileHatchTickable implements IAspectContainer, IEssentiaTransport {
    public static final int GUGU_SUCTION = 128;

    @Nullable
    private Aspect currentSuction;

    private int suctionExpireTicks;
    private int existTime;

    public TileAspectHatch() {}

    public TileAspectHatch(HatchSpec spec) {
        super(spec);
    }

    public boolean isOutput() {
        return ioRole() == HatchRole.OUTPUT;
    }

    @Nullable
    public AspectList aspectList() {
        return findStorageHandler(AspectList.class);
    }

    @Nullable
    public ThaumcraftPlugin.Tank tank() {
        return findStorageHandler(ThaumcraftPlugin.Tank.class);
    }

    public int capacity() {
        ResourceHandler.Gauge gauge = findStorageHandler(ResourceHandler.Gauge.class);
        return gauge != null
                ? (int) Math.min(Integer.MAX_VALUE, Math.max(1L, gauge.capacity()))
                : ThaumcraftPlugin.defaultOutputCapacity();
    }

    public int room() {
        AspectList tank = aspectList();
        return tank == null ? 0 : Math.max(0, capacity() - tank.visSize());
    }

    public void tickEssentia() {
        if (world == null || world.isRemote || pos == null) {
            return;
        }
        existTime++;
        if (isOutput()) {
            String action = MMCEUConfig.current.hatches.aspectOutputFullAction;
            if (!"halt".equals(action) && !"spill_all".equals(action)) {
                AspectList list = aspectList();
                if (list != null && list.visSize() > capacity()) {
                    spillRandom();
                }
            }
            return;
        }
        if (suctionExpireTicks > 0) {
            suctionExpireTicks--;
            if (suctionExpireTicks == 0) {
                currentSuction = null;
            }
        }
        if (existTime % 5 == 0 && room() > 0) {
            fillFromNeighbors();
        }
    }

    private void fillFromNeighbors() {
        AspectList list = aspectList();
        if (list == null || room() <= 0) {
            return;
        }
        for (EnumFacing face : EnumFacing.VALUES) {
            if (room() <= 0) {
                return;
            }
            if (!(neighbor(face) instanceof IEssentiaTransport transport)) {
                continue;
            }
            EnumFacing opp = face.getOpposite();
            if (!transport.isConnectable(opp)
                    || !transport.canOutputTo(opp)
                    || transport.getEssentiaAmount(opp) <= 0
                    || transport.getSuctionAmount(opp) >= GUGU_SUCTION
                    || GUGU_SUCTION < transport.getMinimumSuction()) {
                continue;
            }
            Aspect target = currentSuction != null ? currentSuction : transport.getEssentiaType(opp);
            if (target == null) {
                continue;
            }
            int taken = transport.takeEssentia(target, 1, opp);
            if (taken > 0) {
                addToContainer(target, taken);
            }
        }
    }

    public void spillRandom() {
        AspectList list = aspectList();
        if (list == null || list.size() == 0) {
            return;
        }
        Aspect[] all = list.getAspects();
        if (all.length == 0) {
            return;
        }
        int idx = world != null ? world.rand.nextInt(all.length) : 0;
        Aspect chosen = all[idx];
        if (chosen == null || list.getAmount(chosen) <= 0) {
            return;
        }
        list.reduce(chosen, 1);
        if (world != null && !world.isRemote && pos != null) {
            AuraHelper.polluteAura(world, pos, chosen == Aspect.FLUX ? 1.0F : 0.25F, true);
        }
        if (existTime % 10 == 0 || list.visSize() <= capacity()) {
            syncUpdate();
        } else {
            markDirty();
        }
    }

    public void spillAll() {
        AspectList list = aspectList();
        if (list == null || list.visSize() <= 0) {
            return;
        }
        int total = list.visSize();
        int flux = list.getAmount(Aspect.FLUX);
        if (world != null && !world.isRemote && pos != null) {
            AuraHelper.polluteAura(world, pos, total * 0.25F, true);
            if (flux > 0) {
                AuraHelper.polluteAura(world, pos, flux * 0.75F, false);
            }
        }
        list.aspects.clear();
        notifyContentChanged(ResourceMask.CUSTOM);
        syncUpdate();
    }

    float polluteOverflow(Aspect aspect, long overflow) {
        if (overflow > 0 && world != null && !world.isRemote && pos != null) {
            float flux = overflow * (aspect == Aspect.FLUX ? 1.0F : 0.25F);
            AuraHelper.polluteAura(world, pos, flux, true);
            return flux;
        }
        return 0.0F;
    }

    void drainPollutedOverflow(float flux) {
        if (flux > 0.0F && world != null && !world.isRemote && pos != null) {
            AuraHelper.drainFlux(world, pos, flux, false);
        }
    }

    private void syncUpdate() {
        markDirty();
        if (world != null && !world.isRemote && pos != null) {
            IBlockState state = world.getBlockState(pos);
            world.notifyBlockUpdate(pos, state, state, 3);
        }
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
        if (contents != null) {
            for (Aspect aspect : contents.getAspects()) {
                if (aspect != null && contents.getAmount(aspect) > 0) {
                    next.add(aspect, contents.getAmount(aspect));
                }
            }
        }
        if (tank.aspects.equals(next.aspects)) {
            return;
        }
        tank.aspects.clear();
        tank.aspects.putAll(next.aspects);
        notifyContentChanged(ResourceMask.CUSTOM);
        syncUpdate();
    }

    @Override
    public boolean doesContainerAccept(Aspect aspect) {
        return aspect != null && !isOutput() && room() > 0;
    }

    @Override
    public int addToContainer(Aspect aspect, int amount) {
        if (amount <= 0 || aspect == null || isOutput()) {
            return Math.max(0, amount);
        }
        int added = Math.min(amount, room());
        if (added > 0) {
            aspectList().add(aspect, added);
            syncUpdate();
        }
        return amount - added;
    }

    @Override
    public boolean takeFromContainer(Aspect aspect, int amount) {
        if (!isOutput() || aspect == null || amount <= 0 || !doesContainerContainAmount(aspect, amount)) {
            return false;
        }
        boolean ok = aspectList().reduce(aspect, amount);
        if (ok) {
            syncUpdate();
        }
        return ok;
    }

    @Override
    public boolean takeFromContainer(AspectList request) {
        if (!isOutput() || request == null || !doesContainerContain(request)) {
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
        syncUpdate();
        return true;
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
    public int containerContains(Aspect aspect) {
        AspectList tank = aspectList();
        return tank == null || aspect == null ? 0 : tank.getAmount(aspect);
    }

    @Override
    public boolean isConnectable(EnumFacing face) {
        return true;
    }

    @Override
    public boolean canInputFrom(EnumFacing face) {
        return !isOutput();
    }

    @Override
    public boolean canOutputTo(EnumFacing face) {
        return isOutput();
    }

    @Override
    public void setSuction(Aspect aspect, int amount) {
        if (!isOutput()) {
            currentSuction = aspect;
            suctionExpireTicks = aspect == null ? 0 : 20;
        }
    }

    @Override
    @Nullable
    public Aspect getSuctionType(EnumFacing face) {
        return isOutput() ? null : currentSuction;
    }

    @Override
    public int getSuctionAmount(EnumFacing face) {
        return !isOutput() && room() > 0 ? GUGU_SUCTION : 0;
    }

    @Override
    public int getMinimumSuction() {
        return 0;
    }

    @Override
    public int takeEssentia(Aspect aspect, int amount, EnumFacing face) {
        if (amount <= 0 || !canOutputTo(face)) {
            return 0;
        }
        int moved = Math.min(amount, containerContains(aspect));
        return moved > 0 && takeFromContainer(aspect, moved) ? moved : 0;
    }

    @Override
    public int addEssentia(Aspect aspect, int amount, EnumFacing face) {
        if (amount <= 0 || !canInputFrom(face)) {
            return 0;
        }
        return amount - addToContainer(aspect, amount);
    }

    @Override
    @Nullable
    public Aspect getEssentiaType(EnumFacing face) {
        AspectList tank = aspectList();
        if (tank == null || tank.size() == 0) {
            return null;
        }
        Aspect[] aspects = tank.getAspectsSortedByAmount();
        return aspects.length == 0 || containerContains(aspects[0]) <= 0 ? null : aspects[0];
    }

    @Override
    public int getEssentiaAmount(EnumFacing face) {
        Aspect primary = getEssentiaType(face);
        return primary == null ? 0 : containerContains(primary);
    }
}
