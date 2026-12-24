package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import net.minecraft.nbt.NBTTagCompound;

import java.util.Objects;

public final class SmartInterfaceBehavior implements HatchBehavior {
    private HatchContext host;
    private String typeKey = "";
    private float value;

    @Override public SmartInterfaceBehavior newInstance() { return new SmartInterfaceBehavior(); }
    @Override public void onAttach(HatchContext ctx) { host = ctx; }
    public String typeKey() { return typeKey; }
    public float value() { return value; }

    public void set(String key, float number) {
        Objects.requireNonNull(key);
        if (!Float.isFinite(number)) throw new IllegalArgumentException("Non-finite smart value");
        if (typeKey.equals(key) && Float.compare(value, number) == 0) return;
        typeKey = key;
        value = number;
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setString("Type", typeKey);
        tag.setFloat("Value", value);
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        typeKey = tag.getString("Type");
        value = tag.getFloat("Value");
    }
}
