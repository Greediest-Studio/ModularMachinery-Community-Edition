package com.shiver.mmceu.structure;

import com.shiver.mmceu.api.structure.BlockMatcher;
import net.minecraft.util.EnumFacing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Compute the deterministic shared palette before publishing work to the orientation workers. */
public final class CompiledStructureSet {
    private final CompiledStructure[] orientations;

    private CompiledStructureSet(CompiledStructure[] orientations) { this.orientations = orientations; }

    public CompiledStructure get(EnumFacing facing) { return orientations[HorizontalRotation.of(facing).ordinal()]; }

    public static CompiledStructureSet compile(StructureBlueprint source) {
        Plan plan = new Plan(source, HorizontalRotation.values());
        CompiledStructure[] result = new CompiledStructure[4];
        for (HorizontalRotation rotation : HorizontalRotation.values()) result[rotation.ordinal()] = plan.compile(rotation);
        return new CompiledStructureSet(result);
    }

    public static CompletableFuture<CompiledStructureSet> compileAsync(StructureBlueprint source, Executor executor) {
        // No worker blocks waiting for another job. A single-thread executor is safe too.
        return CompletableFuture.supplyAsync(() -> new Plan(source, HorizontalRotation.values()), executor)
                .thenCompose(plan -> {
                    List<CompletableFuture<CompiledStructure>> tasks = new ArrayList<>(4);
                    for (HorizontalRotation rotation : HorizontalRotation.values()) {
                        tasks.add(CompletableFuture.supplyAsync(() -> plan.compile(rotation), executor));
                    }
                    return CompletableFuture.allOf(tasks.toArray(new CompletableFuture<?>[0])).thenApply(done -> {
                        CompiledStructure[] result = new CompiledStructure[4];
                        for (int i = 0; i < result.length; i++) result[i] = tasks.get(i).join();
                        return new CompiledStructureSet(result);
                    });
                });
    }

    static final class Plan {
        private final StructureBlueprint source;
        private final BlockMatcher[] palette;
        private final int[][][] remaps = new int[4][][];

        Plan(StructureBlueprint source, HorizontalRotation... rotations) {
            this.source = source;
            Map<BlockMatcher, Integer> ids = new LinkedHashMap<>();
            for (HorizontalRotation rotation : rotations) {
                int[][] tables = new int[source.patterns.size() + 1][];
                for (int i = 0; i < tables.length; i++) {
                    StructureBlueprint.Cells cells = i == 0 ? source.core : source.patterns.get(i - 1).slice;
                    tables[i] = new int[cells.paletteSize()];
                    for (int j = 0; j < tables[i].length; j++) {
                        BlockMatcher matcher = cells.matcher(j).rotated(rotation.rotation);
                        tables[i][j] = ids.computeIfAbsent(matcher, key -> ids.size());
                    }
                }
                remaps[rotation.ordinal()] = tables;
            }
            palette = ids.keySet().toArray(new BlockMatcher[0]);
        }

        CompiledStructure compile(HorizontalRotation rotation) {
            return new CompiledStructure(source, rotation, palette, remaps[rotation.ordinal()]);
        }
    }
}
