package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import net.minecraft.nbt.NBTTagCompound;

/**
 * Control hatch behavior that distributes a controller's effective parallel budget evenly
 * across all active/idle execution threads.
 */
public final class ParallelEqualizerBehavior implements HatchBehavior {
    private HatchContext host;
    private boolean enabled = true;

    @Override public ParallelEqualizerBehavior newInstance() { return new ParallelEqualizerBehavior(); }
    @Override public void onAttach(HatchContext ctx) { host = ctx; }

    public boolean enabled() { return enabled; }

    public void setEnabled(boolean value) {
        if (enabled == value) return;
        enabled = value;
        if (host != null) host.notifyContentChanged(ResourceMask.CONTROL);
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setBoolean("EqualizerEnabled", enabled);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        enabled = !tag.hasKey("EqualizerEnabled") || tag.getBoolean("EqualizerEnabled");
    }
}
