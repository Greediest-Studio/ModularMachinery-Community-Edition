package com.shiver.mmceu.compat.ae2.pattern;

import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.compat.ae2.bus.MEGasSupport;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

public interface PatternGasBuffer {
    boolean isEmpty();

    boolean canAcceptAll(List<?> gases);

    void acceptAll(List<?> gases);

    boolean acceptOne(Object gas);

    void flushTo(MENetworkTransferEndpoint endpoint);

    <H> void collectIfGas(ResourceType<?, ?, H> type, List<H> out);

    void writeToNbt(NBTTagCompound tag);

    void readFromNbt(NBTTagCompound tag);

    void setChangeListener(@Nullable Runnable listener);

    void appendCachedGases(NBTTagList out, int maxEntries);

    @Nullable
    static PatternGasBuffer create(Runnable listener) {
        try {
            Class.forName("mekanism.api.gas.GasStack", false, PatternGasBuffer.class.getClassLoader());
            return MEGasSupport.newPatternGasBuffer(listener);
        } catch (ClassNotFoundException | LinkageError ignored) {
            return null;
        }
    }
}
