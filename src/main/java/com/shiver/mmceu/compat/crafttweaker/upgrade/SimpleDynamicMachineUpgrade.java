package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import com.shiver.mmceu.compat.crafttweaker.callback.IFunction;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.data.IData;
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
    private UpgradeBehavior bus;
    private int slot = -1;
    private long position;
    private ItemStack original;
    private boolean itemAccessed, itemChanged;
    private IFunction<SimpleDynamicMachineUpgrade, String[]> descriptionHandler = null;
    private IFunction<SimpleDynamicMachineUpgrade, String[]> busGuiDescriptionHandler = null;

    private IData itemData = ScriptData.empty();
    private IData customData = ScriptData.empty();

    public SimpleDynamicMachineUpgrade(final UpgradeType type) {
        super(type);
    }

    @ZenGetter("itemData")
    public IData getItemData() {
        itemAccessed = true;
        return itemData;
    }

    @ZenSetter("itemData")
    public void setItemData(final IData itemData) {
        itemAccessed = true;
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
        if (durability <= 0 || parentStack.isEmpty() || !parentStack.isItemStackDamageable()) {
            return;
        }
        itemChanged = true;
        long damage = (long) parentStack.getItemDamage() + durability;
        if (damage >= parentStack.getMaxDamage()) {
            parentStack.shrink(1);
            if (!parentStack.isEmpty()) {
                parentStack.setItemDamage(0);
            }
        } else {
            parentStack.setItemDamage((int) damage);
        }
    }

    void bind(UpgradeBehavior bus, int slot) {
        this.bus = bus;
        this.slot = slot;
        position = bus.busPosition();
        original = bus.handler().getSlotDirect(slot);
    }

    public void saveLocation(NBTTagCompound tag) {
        if (slot < 0) {
            return;
        }
        tag.setLong("Bus", position);
        tag.setInteger("Slot", slot);
    }

    public void restoreLocation(NBTTagCompound tag) {
        if (!tag.hasKey("Slot")) {
            return;
        }
        slot = tag.getInteger("Slot");
        position = tag.getLong("Bus");
    }

    public boolean sameSlot(SimpleDynamicMachineUpgrade other) {
        if (slot < 0 || slot != other.slot) {
            return false;
        }
        return bus != null && other.bus != null ? bus == other.bus : position == other.position;
    }

    public void prepareItemChange() {
        if (bus == null || !itemAccessed || parentStack.isEmpty()) {
            return;
        }
        itemAccessed = false;
        NBTTagCompound previous = original.hasTagCompound() ? original.getTagCompound() : new NBTTagCompound();
        NBTTagCompound next = writeItemNBT();
        if (previous.equals(next)) {
            return;
        }
        NBTTagCompound tag = parentStack.hasTagCompound() ? parentStack.getTagCompound() : new NBTTagCompound();
        for (String key : previous.getKeySet()) {
            if (!next.hasKey(key) && !"MMCEUUpgrades".equals(key)) {
                tag.removeTag(key);
            }
        }
        for (String key : next.getKeySet()) {
            if (!"MMCEUUpgrades".equals(key) && !next.getTag(key).equals(previous.getTag(key))) {
                tag.setTag(key, next.getTag(key));
            }
        }
        parentStack.setTagCompound(tag.isEmpty() ? null : tag);
        itemChanged = true;
    }

    public void flushItemChange() {
        if (bus == null || !itemChanged) {
            return;
        }
        itemChanged = false;
        if (bus.handler().getSlotDirect(slot) != original) {
            return;
        }
        bus.handler().setStackInSlot(slot, parentStack);
        original = bus.handler().getSlotDirect(slot);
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
        return busGuiDescriptionHandler == null
                ? Collections.emptyList()
                : Arrays.asList(busGuiDescriptionHandler.apply(this));
    }

    @Override
    public SimpleDynamicMachineUpgrade copy(ItemStack owner) {
        SimpleDynamicMachineUpgrade upgrade = new SimpleDynamicMachineUpgrade(getType());
        upgrade.descriptionHandler = descriptionHandler;
        upgrade.busGuiDescriptionHandler = busGuiDescriptionHandler;
        upgrade.eventProcessor.putAll(eventProcessor);
        upgrade.copyStaticModifiers(this);
        upgrade.parentStack = owner;
        if (!owner.isEmpty()) {
            upgrade.readItemNBT(owner.hasTagCompound() ? owner.getTagCompound().copy() : new NBTTagCompound());
        }
        return upgrade;
    }
}
