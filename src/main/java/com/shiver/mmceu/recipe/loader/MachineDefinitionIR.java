package com.shiver.mmceu.recipe.loader;

import com.shiver.mmceu.structure.MachineBehaviorSpec;
import com.shiver.mmceu.structure.MachineMeta;
import com.shiver.mmceu.structure.MachineVisualSpec;
import com.shiver.mmceu.structure.StructureBlueprint;

import java.util.Objects;

/** MachineMeta owns the normalized ID, display fields, modes, slot limit and blueprint flag. */
public final class MachineDefinitionIR {
    public final String sourceLocation;
    public final MachineMeta meta;
    public final StructureBlueprint blueprint;
    public final MachineBehaviorSpec behavior;
    public final MachineVisualSpec visual;

    public MachineDefinitionIR(String sourceLocation, MachineMeta meta, StructureBlueprint blueprint,
                               MachineBehaviorSpec behavior, MachineVisualSpec visual) {
        this.sourceLocation = Objects.requireNonNull(sourceLocation);
        this.meta = Objects.requireNonNull(meta);
        this.blueprint = Objects.requireNonNull(blueprint);
        this.behavior = Objects.requireNonNull(behavior);
        this.visual = Objects.requireNonNull(visual);
    }
}
