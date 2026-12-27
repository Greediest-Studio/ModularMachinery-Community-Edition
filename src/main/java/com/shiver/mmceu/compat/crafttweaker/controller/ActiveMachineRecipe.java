package com.shiver.mmceu.compat.crafttweaker.controller;

import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.machine.component.ExecutionSlotPool.Slot;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.data.IData;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.ActiveMachineRecipe")
public final class ActiveMachineRecipe {
    private final ResourceLocation id;
    private Slot slot;
    private int tick, totalTick, parallelism, maxParallelism;
    private long groupId;
    private boolean crafting;
    private IData data;

    public ActiveMachineRecipe(ResourceLocation id, int duration, int parallel, long groupId) {
        this.id = id;
        this.slot = null;
        this.totalTick = duration;
        this.parallelism = maxParallelism = parallel;
        this.groupId = groupId;
    }

    ActiveMachineRecipe(Slot slot, int limit, long groupId) {
        this.slot = slot;
        id = slot.recipeId();
        maxParallelism = limit;
        parallelism = slot.parallelism();
        this.groupId = groupId;
        crafting = true;
    }

    public java.util.List<net.minecraft.item.ItemStack> getDynamicOutputs() {
        return slot == null ? java.util.Collections.emptyList() : slot.dynamicOutputs();
    }

    public ResourceLocation id() {
        return id;
    }

    public void finished() {
        tick = getTick();
        totalTick = getTotalTick();
        slot = null;
        crafting = false;
    }

    public void restoreData(NBTTagCompound tag) {
        data = ScriptData.read(tag);
    }

    @ZenGetter("maxParallelism")
    public int getMaxParallelism() {
        return maxParallelism;
    }

    @ZenSetter("maxParallelism")
    public void setMaxParallelism(int maxParallelism) {
        this.maxParallelism = Math.max(1, maxParallelism);
    }

    @ZenGetter("parallelism")
    public int getParallelism() {
        return parallelism;
    }

    @ZenSetter("parallelism")
    public void setParallelism(int parallelism) {
        this.parallelism = parallelism;
    }

    @ZenGetter("tick")
    public int getTick() {
        return slot == null ? tick : (int) slot.elapsedTicks();
    }

    @ZenSetter("tick")
    public void setTick(int tick) {
        if (tick >= 0) {
            if (slot == null) {
                this.tick = tick;
            } else {
                slot.progress(tick, slot.durationTicks());
            }
        }
    }

    @ZenGetter("totalTick")
    public int getTotalTick() {
        return slot == null ? totalTick : (int) slot.durationTicks();
    }

    @ZenSetter("totalTick")
    public void setTotalTick(int totalTick) {
        if (totalTick <= 0) {
            return;
        }
        if (slot == null) {
            this.totalTick = totalTick;
        } else {
            slot.progress(slot.elapsedTicks(), totalTick);
        }
    }

    @ZenGetter("registryName")
    public String getRegistryName() {
        return id.getPath();
    }

    @ZenGetter("data")
    public IData getData() {
        if (data == null) data = ScriptData.empty();
        return data;
    }

    @ZenSetter("data")
    public void setData(IData data) {
        this.data = ScriptData.read(ScriptData.write(data));
    }

    public NBTTagCompound getDataCompound() {
        return data == null ? new NBTTagCompound() : ScriptData.write(data);
    }

    public NBTTagCompound checkData() {
        return data == null ? null : ScriptData.write(data);
    }

    @ZenGetter("groupId")
    public long getGroupId() {
        return groupId;
    }

    @ZenSetter("groupId")
    public void setGroupId(long groupId) {
        this.groupId = groupId;
    }

    @ZenGetter("isCrafting")
    public boolean isCrafting() {
        return crafting && (slot == null || slot.active());
    }

    @ZenSetter("isCrafting")
    public void setCrafting(boolean crafting) {
        this.crafting = crafting;
    }
}
