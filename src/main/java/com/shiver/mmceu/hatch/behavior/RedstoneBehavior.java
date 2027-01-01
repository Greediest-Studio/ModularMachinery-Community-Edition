package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;

public final class RedstoneBehavior implements HatchBehavior {
    public enum Mode {
        IGNORE,
        HIGH,
        LOW,
        PULSE
    }

    private final Mode initial;
    private HatchContext host;
    private Mode mode;
    private boolean powered, pending;

    public RedstoneBehavior() {
        this(Mode.IGNORE);
    }

    public RedstoneBehavior(Mode initial) {
        this.initial = mode = Objects.requireNonNull(initial);
    }

    @Override
    public RedstoneBehavior newInstance() {
        return new RedstoneBehavior(initial);
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
    }

    @Override
    public void onLoad(HatchContext ctx) {
        if (ctx.world() != null && !ctx.world().isRemote) {
            setPowered(ctx.world().isBlockPowered(ctx.pos()));
        }
    }

    @Override
    public void onNeighborChanged(HatchContext ctx, BlockPos from) {
        setPowered(ctx.world().isBlockPowered(ctx.pos()));
    }

    public Mode mode() {
        return mode;
    }

    public boolean powered() {
        return powered;
    }

    public void setMode(Mode value) {
        if (value == mode) {
            return;
        }
        mode = Objects.requireNonNull(value);
        pending = false;
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    public void setPowered(boolean value) {
        if (value == powered) {
            return;
        }
        powered = value;
        if (value && mode == Mode.PULSE) {
            pending = true;
        }
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    public boolean enabled() {
        switch (mode) {
            case HIGH:
                return powered;
            case LOW:
                return !powered;
            case PULSE:
                return pending;
            default:
                return true;
        }
    }

    public boolean tryActivate() {
        if (!enabled()) {
            return false;
        }
        if (mode == Mode.PULSE) {
            pending = false;
            host.notifyContentChanged(ResourceMask.CONTROL);
        }
        return true;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setString("Mode", mode.name());
        tag.setBoolean("Powered", powered);
        tag.setBoolean("Pending", pending);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        mode = tag.hasKey("Mode") ? Mode.valueOf(tag.getString("Mode")) : initial;
        powered = tag.getBoolean("Powered");
        pending = mode == Mode.PULSE && tag.getBoolean("Pending");
    }
}
