package com.shiver.mmceu.machine;

import com.shiver.mmceu.api.structure.StructureAccess;
import com.shiver.mmceu.core.registry.RegistryHolder;
import com.shiver.mmceu.core.registry.RegistrySnapshot;
import com.shiver.mmceu.runtime.MachineRuntimeScheduler;
import com.shiver.mmceu.structure.validation.AutoFormIndex;
import com.shiver.mmceu.structure.validation.AutoFormQueue;
import com.shiver.mmceu.structure.validation.WorldStructureIndex;
import net.minecraft.block.state.IBlockState;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.ResourceLocation;

public abstract class ControllerBinding extends ControllerSync implements AutoFormQueue.Target {
    protected MachineRuntimeScheduler scheduler;
    protected WorldStructureIndex index;
    protected RegistryHolder registry = RegistryHolder.GLOBAL;
    private StructureAccess access;
    private EnumFacing orientation = EnumFacing.NORTH;
    private boolean factory, generic;
    protected boolean automatic;

    void configureGeneric(EnumFacing facing, boolean isFactory) {
        orientation = facing;
        factory = isFactory;
        generic = true;
    }

    public void requestAutoForm() {
        TileController tile = (TileController) this;
        if (index == null
                || tile.structure() != null
                || !generic
                || !getBlueprintStack().isEmpty()
                || isDedicatedController()) {
            return;
        }
        RegistrySnapshot current = registry.current();
        if (current != null) {
            index.autoForm.schedule(this, pos, current.autoForm.candidates(orientation, factory));
        }
    }

    @Override
    public void matched(AutoFormIndex.Candidate candidate, int[] repeats, int[] directions) {
        TileController tile = (TileController) this;
        RegistrySnapshot current = registry.current();
        if (index == null
                || tile.structure() != null
                || !getBlueprintStack().isEmpty()
                || isDedicatedController()
                || current == null
                || current.machines.get(candidate.machine.meta.id) != candidate.machine) {
            return;
        }
        if (!BlockController.bind(tile, current, candidate.machine.meta.id, orientation)) {
            return;
        }
        automatic = true;
        NBTTagCompound saved = takeAutomaticState(candidate.machine.meta.id, orientation);
        if (saved != null) {
            tile.restoreBoundState(saved);
        }
        if (world != null) {
            tile.readPower();
        }
        tile.attachMachine(access, repeats, directions);
    }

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
        if (automatic && tile.structure() != null) {
            NBTTagCompound saved = tile.writeToNBT(new NBTTagCompound());
            tile.clearBinding();
            storePendingNbt(saved);
        }
        if (tile.structure() == null) {
            if (!isDedicatedController()) {
                generic = true;
            }
            if (!getBlueprintStack().isEmpty()) {
                applyBlueprintBinding(tile);
            } else {
                requestAutoForm();
            }
        } else {
            tile.attachMachine(access, null, null);
        }
    }

    void changeBinding(ResourceLocation id, EnumFacing dir) {
        TileController tile = (TileController) this;
        if (index != null) {
            index.autoForm.cancel(this);
        }
        tile.unbindBlueprint();
        if (id != null && BlockController.bind(tile, registry.current(), id, dir)) {
            if (world != null && !world.isRemote) {
                tile.readPower();
            }
            if (scheduler != null) {
                tile.attachMachine(access, null, null);
            } else {
                attachBoundToWorld(tile, registry);
            }
        } else if (id == null) {
            requestAutoForm();
        }
        syncVisual();
    }

    protected void retryBinding(RegistrySnapshot next) {
        TileController tile = (TileController) this;
        if ((generic || automatic) && getBlueprintStack().isEmpty()) {
            requestAutoForm();
            return;
        }
        if (scheduler != null && !getBlueprintStack().isEmpty()) {
            applyBlueprintBinding(tile);
            return;
        }
        NBTTagCompound saved = bindPendingNbt(tile, next);
        if (saved == null) {
            return;
        }
        if (!saved.getBoolean("DedicatedFresh")) {
            tile.restoreBoundState(saved);
        }
        if (world != null && !world.isRemote && scheduler == null) {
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
        if (state.getBlock() instanceof BlockController block) {
            controllerKind(block.isFactory());
            if (block.boundMachineId() == null) {
                configureGeneric(state.getValue(BlockController.FACING), block.isFactory());
            } else {
                markDedicated();
            }
        }
        if (tile.structure() == null && hasPendingNbt() && !automatic) {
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
        index.autoForm.cancel(this);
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

    protected boolean factoryController() {
        return factory;
    }

    protected EnumFacing bindingFacing() {
        return orientation;
    }

    protected boolean attachedGeneric() {
        return generic && scheduler != null;
    }
}
