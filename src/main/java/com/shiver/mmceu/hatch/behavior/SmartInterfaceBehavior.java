package com.shiver.mmceu.hatch.behavior;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiAction;
import com.shiver.mmceu.api.hatch.ResourceMask;
import java.util.Objects;
import javax.annotation.Nullable;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;

public final class SmartInterfaceBehavior implements HatchBehavior {
    private HatchContext host;
    private String typeKey = "";
    private float value;

    @Override
    public SmartInterfaceBehavior newInstance() {
        return new SmartInterfaceBehavior();
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
    }

    public String typeKey() {
        return typeKey;
    }

    public float value() {
        return value;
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

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        tag.setString("SmartType", typeKey == null ? "" : typeKey);
        tag.setDouble("SmartValue", value);
        tag.setString("Value", typeKey + "  " + value);
    }

    @Override
    public boolean handleGuiAction(HatchContext ctx, @Nullable EntityPlayerMP player, HatchGuiAction action) {
        switch (action.type()) {
            case SET_SMART_VALUE -> {
                float decoded = action.floatValue();
                if (Float.isFinite(decoded)) {
                    set(typeKey, decoded);
                }
                return true;
            }
            case SET_TEXT -> {
                String safe = action.text().trim();
                if (action.index() == 0) {
                    setTypeKey(safe);
                } else if (action.index() == 1) {
                    try {
                        float parsed = Float.parseFloat(safe);
                        if (Float.isFinite(parsed)) {
                            set(typeKey, parsed);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
                return true;
            }
            case CONTROL_EXACT, CONTROL_STEP -> {
                if (ctx.behavior(GroupInputBehavior.class) != null) {
                    return false;
                }
                float next = action.type() == HatchGuiAction.Type.CONTROL_EXACT
                        ? (float) action.amount()
                        : value + action.amount();
                set(typeKey, next);
                return true;
            }
            default -> {
                return false;
            }
        }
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
