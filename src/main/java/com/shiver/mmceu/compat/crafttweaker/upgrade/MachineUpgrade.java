package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.value.RecipeModifier;
import crafttweaker.annotations.ZenRegister;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;

@ZenRegister
@ZenClass("mods.modularmachinery.MachineUpgrade")
public abstract class MachineUpgrade {

    protected final UpgradeType                                type;
    protected final Map<Class<?>, List<UpgradeEventHandlerCT>> eventProcessor  = new HashMap<>();
    protected final List<StaticUpgradeModifier>                staticModifiers = new ArrayList<>();


    protected int            stackSize          = 1;
    protected NBTTagCompound customDataSnapshot = null;
    protected boolean        customDataReplaced = false;

    public MachineUpgrade(final UpgradeType type) {
        this.type = type;
    }

    public void readNBT(NBTTagCompound tag) {
        customDataSnapshot = null;
        customDataReplaced = false;
    }

    public NBTTagCompound writeNBT() {
        return new NBTTagCompound();
    }

    public boolean hasCustomDataModified() {
        return true;
    }

    protected final NBTTagCompound captureCustomDataBeforeAccess(NBTTagCompound current) {
        if (customDataSnapshot == null && !customDataReplaced) {
            customDataSnapshot = current.copy();
        }
        return current;
    }

    protected final void markCustomDataReplaced(NBTTagCompound previous) {
        if (customDataSnapshot == null && !customDataReplaced) {
            customDataSnapshot = previous.copy();
        }
        customDataReplaced = true;
    }

    protected final boolean isCustomDataDirty(NBTTagCompound current) {
        if (customDataSnapshot == null && !customDataReplaced) {
            return false;
        }
        return !current.equals(customDataSnapshot);
    }

    public void addStaticModifier(final boolean stackable, final String key, final RecipeModifier modifier) {
        if (modifier != null && key != null) {
            staticModifiers.add(new StaticUpgradeModifier(stackable, key, modifier));
        }
    }

    protected void copyStaticModifiers(final MachineUpgrade source) {
        staticModifiers.addAll(source.staticModifiers);
    }

    public void collectStaticModifiers(final Map<String, RecipeModifier> target) {
        if (staticModifiers.isEmpty()) {
            return;
        }
        for (final StaticUpgradeModifier entry : staticModifiers) {
            target.put(entry.key, entry.resolve(stackSize));
        }
    }

    public static final class StaticUpgradeModifier {
        private final boolean        stackable;
        private final String         key;
        private final RecipeModifier modifier;

        public StaticUpgradeModifier(final boolean stackable, final String key, final RecipeModifier modifier) {
            this.stackable = stackable;
            this.key = key;
            this.modifier = modifier;
        }

        public RecipeModifier resolve(final int stackSize) {
            if (stackSize <= 1 || !stackable) {
                return modifier;
            }
            return modifier.stacked(stackSize);
        }
    }

    public abstract MachineUpgrade copy(ItemStack owner);

    @SideOnly(Side.CLIENT)
    public abstract List<String> getDescriptions();

    public abstract List<String> getBusGUIDescriptions();

    public void addEventHandler(Class<?> eventClass, UpgradeEventHandlerCT handler) {
        eventProcessor.computeIfAbsent(eventClass, v -> new ArrayList<>()).add(handler);
    }

    public List<UpgradeEventHandlerCT> getEventHandlers(Class<?> eventClass) {
        return eventProcessor.getOrDefault(eventClass, Collections.emptyList());
    }

    public int incrementStackSize(int increment) {
        return stackSize += increment;
    }

    public int decrementStackSize(int decrement) {
        return stackSize -= decrement;
    }

    @ZenGetter("stackSize")
    public int getStackSize() {
        return stackSize;
    }

    public UpgradeType getType() {
        return type;
    }

}
