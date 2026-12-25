package com.shiver.mmceu.recipe.loader;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class DefinitionIRBundle {
    public final List<MachineDefinitionIR> machines;
    public final List<MachinePatchIR> machinePatches;
    public final List<RecipeDefinitionIR> recipes;
    public final List<AdapterBindingIR> adapters;
    public final LoadReport report;

    private DefinitionIRBundle(Builder builder) {
        machines = freeze(builder.machines);
        machinePatches = freeze(builder.machinePatches);
        recipes = freeze(builder.recipes);
        adapters = freeze(builder.adapters);
        report = builder.report.build();
    }

    static <T> List<T> freeze(Collection<T> values) {
        List<T> copy = new ArrayList<>(values);
        copy.forEach(Objects::requireNonNull);
        return Collections.unmodifiableList(copy);
    }

    public static final class Builder {
        private final List<MachineDefinitionIR> machines = new ArrayList<>();
        private final List<MachinePatchIR> machinePatches = new ArrayList<>();
        private final List<RecipeDefinitionIR> recipes = new ArrayList<>();
        private final List<AdapterBindingIR> adapters = new ArrayList<>();
        public final LoadReport.Builder report = new LoadReport.Builder();

        public Builder add(MachineDefinitionIR machine) {
            machines.add(machine);
            return this;
        }

        public Builder add(MachinePatchIR patch) {
            machinePatches.add(patch);
            return this;
        }

        public Builder add(RecipeDefinitionIR recipe) {
            recipes.add(recipe);
            return this;
        }

        public Builder add(AdapterBindingIR adapter) {
            adapters.add(adapter);
            return this;
        }

        public Builder add(DefinitionIRBundle other) {
            machines.addAll(other.machines);
            machinePatches.addAll(other.machinePatches);
            recipes.addAll(other.recipes);
            adapters.addAll(other.adapters);
            report.add(other.report);
            return this;
        }

        public DefinitionIRBundle build() {
            return new DefinitionIRBundle(this);
        }
    }
}
