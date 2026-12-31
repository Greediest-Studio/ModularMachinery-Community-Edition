package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.ResourceMask;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

public final class ParallelBehavior implements HatchBehavior {
    private final int limit;
    private int enabled;
    private HatchContext host;

    public ParallelBehavior(int limit) {
        if (limit < 1) {
            throw new IllegalArgumentException("Parallel limit must be positive");
        }
        this.limit = limit;
        enabled = limit;
    }

    @Override
    public ParallelBehavior newInstance() {
        return new ParallelBehavior(limit);
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
    }

    public int maxParallel() {
        return limit;
    }

    public int parallel() {
        return enabled;
    }

    public void setParallel(int value) {
        if (value < 0 || value > limit) {
            throw new IllegalArgumentException("Parallel outside 0.." + limit);
        }
        if (enabled == value) {
            return;
        }
        enabled = value;
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        tag.setLong("Amount", enabled);
        tag.setLong("Capacity", limit);
        tag.setInteger("Parallel", enabled);
        tag.setInteger("MaxParallel", limit);
        tag.setString("UnitKey", "gui.hatch.unit.parallel");
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        int target;
        switch (action.type()) {
            case SET_PARALLEL -> {
                target = action.amount();
                if (target < 0 || target > limit) {
                    return false;
                }
            }
            case CONTROL_EXACT -> target = action.amount();
            case CONTROL_STEP -> target = enabled + action.amount();
            default -> {
                return false;
            }
        }
        setParallel(Math.min(limit, Math.max(0, target)));
        return true;
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setInteger("Limit", limit);
        tag.setInteger("Enabled", enabled);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        String key = tag.hasKey("Enabled") ? "Enabled" : "parallelism";
        enabled = tag.hasKey(key) ? Math.max(0, Math.min(limit, tag.getInteger(key))) : limit;
    }
}
