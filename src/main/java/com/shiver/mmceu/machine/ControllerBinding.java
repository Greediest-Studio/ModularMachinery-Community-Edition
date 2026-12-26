package com.shiver.mmceu.machine;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import com.shiver.mmceu.structure.validation.WorldStructureIndex;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;

public abstract class ControllerBinding extends ControllerSync {
    protected MachineRuntimeScheduler scheduler;
    protected WorldStructureIndex index;
    protected RegistryHolder registry = RegistryHolder.GLOBAL;
    private StructureAccess access;
    private boolean factory;

    public void attach(MachineRuntimeScheduler scheduler, WorldStructureIndex index, StructureAccess access) {
        attach(scheduler, index, access, RegistryHolder.GLOBAL);
    }

    public void attach(
            MachineRuntimeScheduler scheduler,
            WorldStructureIndex index,
            StructureAccess access,
            RegistryHolder holder) {
        if (this.scheduler != null) {
            throw new IllegalStateException("Controller already attached");
        }
        TileController tile = (TileController) this;
        this.scheduler = scheduler;
        this.index = index;
        this.access = access;
        registry = holder;
        registry.register(tile);
        if (tile.structure() == null) {
            retryBinding(holder.current());
        } else {
            tile.attachMachine(access);
        }
    }

    protected void retryBinding(RegistrySnapshot next) {
        TileController tile = (TileController) this;
        NBTTagCompound saved = bindPendingNbt(tile, next);
        if (saved == null) {
            return;
        }
        if (!saved.getBoolean("DedicatedFresh")) {
            tile.restoreBoundState(saved);
        }
        if (scheduler != null) {
            tile.attachMachine(access);
        } else if (world != null && !world.isRemote) {
            clearPendingListener(tile, registry);
            tile.readPower();
            attachBoundToWorld(tile, registry);
            syncVisual();
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        visualChanged(true);
        if (world == null || world.isRemote || scheduler != null) {
            return;
        }
        TileController tile = (TileController) this;
        IBlockState state = world.getBlockState(pos);
        if (!(state.getBlock() instanceof BlockController block)) return;
        EnumFacing facing = state.getValue(BlockController.FACING);
        if (tile.structure() != null
                && (!block.boundMachineId().equals(tile.machineId())
                        || facing != tile.facing()
                        || block.isFactory() != isFactoryMachine())) {
            tile.releaseMachine();
        }
        controllerKind(block.isFactory());
        if (tile.structure() == null && !pendingMatches(block.boundMachineId(), facing, block.isFactory())) {
            deferDedicatedBinding(block.boundMachineId(), facing, block.defaultColor());
        }
        if (tile.structure() == null) {
            NBTTagCompound saved = bindPendingNbt(tile, registry.current());
            if (saved == null) {
                registerPendingListener(tile, registry);
                syncFormedState();
                return;
            }
            if (!saved.getBoolean("DedicatedFresh")) {
                tile.restoreBoundState(saved);
            }
        }
        tile.readPower();
        attachBoundToWorld(tile, registry);
        syncFormedState();
    }

    public void detach() {
        TileController tile = (TileController) this;
        visualChanged(false);
        clearPendingListener(tile, registry);
        if (scheduler == null) {
            return;
        }
        registry.unregister(tile);
        tile.detachMachine();
        scheduler = null;
        index = null;
        access = null;
    }

    @Override
    public void onChunkUnload() {
        detach();
        super.onChunkUnload();
    }

    @Override
    public void invalidate() {
        detach();
        super.invalidate();
    }

    void controllerKind(boolean isFactory) {
        factory = isFactory;
    }

    public boolean isFactoryMachine() {
        return factory;
    }
}
