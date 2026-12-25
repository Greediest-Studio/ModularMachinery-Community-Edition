package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import java.util.Objects;
import net.minecraft.nbt.NBTTagCompound;

public final class SmartInterfaceBehavior implements HatchBehavior {
    public enum ValueMode {
        NUMBER,
        STRING
    }

    private final ValueMode mode;
    private HatchContext host;
    private String typeKey = "";
    private float value;
    private String stringValue = "";

    public SmartInterfaceBehavior() {
        this(ValueMode.NUMBER);
    }

    public SmartInterfaceBehavior(ValueMode mode) {
        this.mode = Objects.requireNonNull(mode);
    }

    @Override
    public SmartInterfaceBehavior newInstance() {
        return new SmartInterfaceBehavior(mode);
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
    }

    public ValueMode valueMode() {
        return mode;
    }

    public boolean isStringMode() {
        return mode == ValueMode.STRING;
    }

    public String typeKey() {
        return typeKey;
    }

    public float value() {
        return value;
    }

    public String stringValue() {
        return stringValue;
    }

    public void setTypeKey(String key) {
        Objects.requireNonNull(key);
        if (typeKey.equals(key)) {
            return;
        }
        typeKey = key;
        if (host != null) {
            host.notifyContentChanged(ResourceMask.CONTROL);
        }
    }

    public void set(String key, float number) {
        Objects.requireNonNull(key);
        if (!Float.isFinite(number)) {
            throw new IllegalArgumentException("Non-finite smart value");
        }
        if (typeKey.equals(key) && Float.compare(value, number) == 0) {
            return;
        }
        typeKey = key;
        value = number;
        if (host != null) {
            host.notifyContentChanged(ResourceMask.CONTROL);
        }
    }

    public void setString(String key, String text) {
        Objects.requireNonNull(key);
        Objects.requireNonNull(text);
        if (typeKey.equals(key) && stringValue.equals(text)) {
            return;
        }
        typeKey = key;
        stringValue = text;
        if (host != null) {
            host.notifyContentChanged(ResourceMask.CONTROL);
        }
    }

    @Override
    public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
        tag.setString("Type", typeKey);
        tag.setFloat("Value", value);
        if (mode == ValueMode.STRING || !stringValue.isEmpty()) {
            tag.setString("StringValue", stringValue);
        }
    }

    @Override
    public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
        typeKey = tag.getString("Type");
        value = tag.getFloat("Value");
        stringValue = tag.hasKey("StringValue") ? tag.getString("StringValue") : "";
    }
}
