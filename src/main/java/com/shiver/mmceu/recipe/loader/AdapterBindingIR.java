package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.recipe.adapter.AdapterBinding;
import java.util.Objects;
import net.minecraft.util.ResourceLocation;

public final class AdapterBindingIR {
    public final String sourceLocation;
    public final ResourceLocation machineId, sourceId;
    public final AdapterBinding binding;

    public AdapterBindingIR(String sourceLocation, AdapterBinding binding) {
        this.sourceLocation = Objects.requireNonNull(sourceLocation);
        this.binding = Objects.requireNonNull(binding);
        machineId = binding.machine;
        sourceId = binding.source;
    }
}
