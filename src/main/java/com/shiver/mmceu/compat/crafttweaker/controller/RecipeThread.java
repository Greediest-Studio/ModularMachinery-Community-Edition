package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import crafttweaker.annotations.ZenRegister;
import java.util.LinkedHashMap;
import java.util.Map;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;

@ZenRegister
@ZenClass("mods.modularmachinery.RecipeThread")
public abstract class RecipeThread {
    private final Slot slot;
    private final Map<String, RecipeModifier> permanent = new LinkedHashMap<>();
    private final Map<String, RecipeModifier> temporary = new LinkedHashMap<>();
    private ActiveMachineRecipe active;
    private String status = "";

    protected RecipeThread(Slot slot) {
        this.slot = slot;
    }

    public Slot slot() {
        return slot;
    }

    public void started(int limit, long groupId) {
        active = new ActiveMachineRecipe(slot, limit, groupId);
    }

    public void released() {
        if (active != null) {
            active.finished();
        }
        active = null;
        temporary.clear();
        status = "";
    }

    public void reset() {
        temporary.clear();
        permanent.clear();
    }

    public void write(net.minecraft.nbt.NBTTagCompound tag) {
        tag.setTag("Permanent", RecipeModifier.write(permanent));
        tag.setTag("Temporary", RecipeModifier.write(temporary));
    }

    public void read(net.minecraft.nbt.NBTTagCompound tag) {
        RecipeModifier.read(tag.getCompoundTag("Permanent"), permanent);
        RecipeModifier.read(tag.getCompoundTag("Temporary"), temporary);
    }

    private void changed() {
        if (slot != null) {
            slot.modifiersChanged();
        }
    }

    public String status() {
        return status;
    }

    public boolean hasFactors() {
        return !permanent.isEmpty() || !temporary.isEmpty();
    }

    public void collect(Map<String, RecipeModifier> target) {
        target.putAll(permanent);
        target.putAll(temporary);
    }

    @ZenGetter("activeRecipe")
    public ActiveMachineRecipe getActiveRecipe() {
        if (slot == null || !slot.active()) {
            return null;
        }
        if (active == null) {
            started(slot.parallelism(), 0);
        }
        return active;
    }

    @ZenMethod
    public void addModifier(String name, RecipeModifier modifier) {
        temporary.put(name, modifier);
        changed();
    }

    @ZenMethod
    public void removeModifier(String name) {
        temporary.remove(name);
        changed();
    }

    @ZenMethod
    public boolean hasModifier(String name) {
        return temporary.containsKey(name);
    }

    @ZenMethod
    public void addPermanentModifier(String name, RecipeModifier modifier) {
        permanent.put(name, modifier);
        changed();
    }

    @ZenMethod
    public boolean hasPermanentModifier(String name) {
        return permanent.containsKey(name);
    }

    @ZenMethod
    public void removePermanentModifier(String name) {
        permanent.remove(name);
        changed();
    }

    @ZenMethod
    public void setStatusInfo(String info) {
        status = info;
    }
}
