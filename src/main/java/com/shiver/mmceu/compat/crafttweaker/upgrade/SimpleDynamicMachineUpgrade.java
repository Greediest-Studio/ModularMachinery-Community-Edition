package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.callback.IFunction;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.data.IData;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import crafttweaker.api.item.IItemStack;
import crafttweaker.api.minecraft.CraftTweakerMC;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenMethod;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.SimpleDynamicMachineUpgrade")
public class SimpleDynamicMachineUpgrade extends MachineUpgrade {
    private ItemStack parentStack = ItemStack.EMPTY;
    private IFunction<SimpleDynamicMachineUpgrade, String[]> descriptionHandler       = null;
    private IFunction<SimpleDynamicMachineUpgrade, String[]> busGuiDescriptionHandler = null;

    private IData itemData = ScriptData.empty();
    private IData customData = ScriptData.empty();

    public SimpleDynamicMachineUpgrade(final UpgradeType type) {
        super(type);
    }

    @ZenGetter("itemData")
    public IData getItemData() {
        return itemData;
    }

    @ZenSetter("itemData")
    public void setItemData(final IData itemData) {
        this.itemData = ScriptData.read(ScriptData.write(itemData));
    }

    @ZenGetter("customData")
    public IData getCustomData() {
        captureCustomDataBeforeAccess(writeNBT());
        return customData;
    }

    @ZenSetter("customData")
    public void setCustomData(final IData customData) {
        markCustomDataReplaced(writeNBT());
        this.customData = ScriptData.read(ScriptData.write(customData));
    }

    @Override
    public boolean hasCustomDataModified() {
        return isCustomDataDirty(writeNBT());
    }

    @ZenGetter("parentStack")
    public IItemStack getParentStackCT() {
        return CraftTweakerMC.getIItemStack(parentStack);
    }

    @ZenMethod
    public void decrementItemDurability(final int durability) {
        if (durability <= 0 || parentStack.isEmpty() || !parentStack.isItemStackDamageable()) return;
        int damage = parentStack.getItemDamage() + durability;
        if (damage >= parentStack.getMaxDamage()) parentStack.shrink(1);
        else parentStack.setItemDamage(damage);
    }

    public void setDescriptionHandler(final IFunction<SimpleDynamicMachineUpgrade, String[]> handler) {
        this.descriptionHandler = handler;
    }

    public void setBusGUIDescriptionHandler(final IFunction<SimpleDynamicMachineUpgrade, String[]> handler) {
        this.busGuiDescriptionHandler = handler;
    }

    public void readItemNBT(final NBTTagCompound tag) {
        itemData = ScriptData.read(tag);
    }

    public NBTTagCompound writeItemNBT() {
        return ScriptData.write(itemData);
    }

    @Override
    public void readNBT(final NBTTagCompound tag) {
        super.readNBT(tag);
        customData = ScriptData.read(tag);
    }

    @Override
    public NBTTagCompound writeNBT() {
        return ScriptData.write(customData);
    }

    @Override
    public List<String> getDescriptions() {
        return descriptionHandler == null ? Collections.emptyList() : Arrays.asList(descriptionHandler.apply(this));
    }

    @Override
    public List<String> getBusGUIDescriptions() {
        return busGuiDescriptionHandler == null ? Collections.emptyList() : Arrays.asList(busGuiDescriptionHandler.apply(this));
    }

    @Override
    public SimpleDynamicMachineUpgrade copy(ItemStack owner) {
        SimpleDynamicMachineUpgrade upgrade = new SimpleDynamicMachineUpgrade(getType());
        upgrade.descriptionHandler = descriptionHandler;
        upgrade.busGuiDescriptionHandler = busGuiDescriptionHandler;
        upgrade.eventProcessor.putAll(eventProcessor);
        upgrade.copyStaticModifiers(this);
        upgrade.parentStack = owner;
        return upgrade;
    }

}
