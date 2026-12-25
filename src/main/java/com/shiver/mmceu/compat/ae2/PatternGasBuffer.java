package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.resource.ResourceType;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Mekanism-free facade for optional gas storage inside {@link PatternSlotTable}.
 * Implementations are instantiated lazily via {@link MEGasSupport} only when Mekanism is present.
 */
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
