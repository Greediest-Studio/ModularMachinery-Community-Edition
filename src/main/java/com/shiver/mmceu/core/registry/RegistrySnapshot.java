package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.recipe.CompiledRecipeBook;
import com.shiver.mmceu.recipe.loader.LoadReport;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.validation.AutoFormIndex;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.util.ResourceLocation;

public final class RegistrySnapshot {
    private static final AtomicLong SEQUENCE = new AtomicLong();
    public final long snapshotVersion, compilationNanos;
    public final Map<ResourceLocation, MachineDefinition> machines;
    public final Map<ResourceLocation, CompiledRecipeBook> books;
    public final LoadReport report;
    public final AutoFormIndex autoForm;

    RegistrySnapshot(
            Map<ResourceLocation, MachineDefinition> machines,
            Map<ResourceLocation, CompiledRecipeBook> books,
            LoadReport report,
            long nanos) {
        this.machines = Collections.unmodifiableMap(new LinkedHashMap<>(machines));
        this.books = Collections.unmodifiableMap(new LinkedHashMap<>(books));
        this.report = report;
        this.autoForm = new AutoFormIndex(this.machines.values());
        this.compilationNanos = nanos;
        snapshotVersion = SEQUENCE.incrementAndGet();
    }
}
