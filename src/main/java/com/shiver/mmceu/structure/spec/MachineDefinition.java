package com.shiver.mmceu.structure.spec;

import com.shiver.mmceu.structure.compiled.CompiledStructureSet;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public final class MachineDefinition {
    public final MachineMeta meta;
    public final StructureBlueprint blueprint;
    public final MachineBehaviorSpec behavior;
    public final MachineVisualSpec visual;
    public final CompiledStructureSet compiled;

    public MachineDefinition(
            MachineMeta meta, StructureBlueprint blueprint, MachineBehaviorSpec behavior, MachineVisualSpec visual) {
        this(meta, blueprint, behavior, visual, CompiledStructureSet.compile(blueprint));
    }

    private MachineDefinition(
            MachineMeta meta,
            StructureBlueprint blueprint,
            MachineBehaviorSpec behavior,
            MachineVisualSpec visual,
            CompiledStructureSet compiled) {
        this.meta = Objects.requireNonNull(meta);
        this.blueprint = Objects.requireNonNull(blueprint);
        this.behavior = Objects.requireNonNull(behavior);
        this.visual = Objects.requireNonNull(visual);
        this.compiled = compiled;
    }

    public static CompletableFuture<MachineDefinition> compileAsync(
            MachineMeta meta,
            StructureBlueprint blueprint,
            MachineBehaviorSpec behavior,
            MachineVisualSpec visual,
            Executor executor) {
        return CompiledStructureSet.compileAsync(blueprint, executor)
                .thenApply(set -> new MachineDefinition(meta, blueprint, behavior, visual, set));
    }
}
