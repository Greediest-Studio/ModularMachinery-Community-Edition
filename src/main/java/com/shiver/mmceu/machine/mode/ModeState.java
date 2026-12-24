package com.shiver.mmceu.machine.mode;

import net.minecraft.nbt.NBTTagCompound;

import java.util.List;

public final class ModeState {
    private final ControllerMode[] modes;
    private final Runnable changed;
    private int index;
    private long version;

    public ModeState(List<String> ids, Runnable changed) {
        this.changed = changed;
        modes = new ControllerMode[Math.max(1, ids.size())];
        for (int i = 0; i < modes.length; i++) {
            String id = ids.isEmpty() ? "default" : ids.get(i);
            if (!ids.isEmpty() && ids.indexOf(id) != i) throw new IllegalArgumentException("Duplicate mode " + id);
            modes[i] = new ControllerMode(id, i, id);
        }
    }

    public ControllerMode current() { return modes[index]; }
    public long version() { return version; }

    public boolean select(int next) {
        if (next < 0 || next >= modes.length) throw new IllegalArgumentException("Unknown mode");
        if (index == next) return false;
        index = next;
        version++;
        changed.run();
        return true;
    }

    public void write(NBTTagCompound tag) {
        tag.setString("Mode", current().id);
        tag.setLong("ModeVersion", version);
    }

    public void read(NBTTagCompound tag) {
        version = Math.max(version, tag.getLong("ModeVersion"));
        for (ControllerMode mode : modes) {
            if (mode.id.equals(tag.getString("Mode"))) {
                index = mode.bitIndex;
                return;
            }
        }
        index = 0;
        version++;
    }
}
