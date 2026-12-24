package com.shiver.mmceu.compat.crafttweaker.upgrade;

import com.shiver.mmceu.compat.crafttweaker.callback.IFunction;
import crafttweaker.annotations.ZenRegister;
import crafttweaker.api.data.IData;
import com.shiver.mmceu.compat.crafttweaker.ScriptData;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import stanhebben.zenscript.annotations.ZenClass;
import stanhebben.zenscript.annotations.ZenGetter;
import stanhebben.zenscript.annotations.ZenSetter;

@ZenRegister
@ZenClass("mods.modularmachinery.SimpleMachineUpgrade")
public class SimpleMachineUpgrade extends MachineUpgrade {
    private final List<String>                              descriptions             = new ArrayList<>();
    private       IFunction<SimpleMachineUpgrade, String[]> busGuiDescriptionHandler = null;
    private IData customData = ScriptData.empty();

    public SimpleMachineUpgrade(final UpgradeType type) {
        super(type);
    }

    @Override
    public SimpleMachineUpgrade copy(ItemStack owner) {
        SimpleMachineUpgrade upgrade = new SimpleMachineUpgrade(getType());
        upgrade.descriptions.addAll(descriptions);
        upgrade.busGuiDescriptionHandler = busGuiDescriptionHandler;
        upgrade.eventProcessor.putAll(eventProcessor);
        upgrade.copyStaticModifiers(this);
        return upgrade;
    }

    public void addDescription(String desc) {
        descriptions.add(desc);
    }

    public void setBusGUIDescriptionHandler(final IFunction<SimpleMachineUpgrade, String[]> handler) {
        this.busGuiDescriptionHandler = handler;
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
        return descriptions;
    }

    @Override
    public List<String> getBusGUIDescriptions() {
        return busGuiDescriptionHandler == null ? Collections.emptyList() : Arrays.asList(busGuiDescriptionHandler.apply(this));
    }
}
