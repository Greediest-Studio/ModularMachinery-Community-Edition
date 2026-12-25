package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.LoadReport;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class ReloadCoordinator {
    private final RegistryHolder holder;
    private final RegistrySnapshotCompiler compiler;
    private final Supplier<DefinitionIRBundle> json;
    private final Supplier<DefinitionIRBundle> scripts;
    private boolean loading;

    public ReloadCoordinator(
            RegistryHolder holder,
            ResourceTypeRegistry types,
            AdapterRegistry adapters,
            int workers,
            Supplier<DefinitionIRBundle> json,
            Supplier<DefinitionIRBundle> scripts) {
        this.holder = holder;
        this.compiler = new RegistrySnapshotCompiler(types, adapters, workers);
        this.json = json;
        this.scripts = scripts;
    }

    public static ReloadCoordinator forMachinery(
            ResourceTypeRegistry types,
            AdapterRegistry adapters,
            Path machinery,
            Supplier<DefinitionIRBundle> scripts) {
        int workers = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
        ParallelJsonDefinitionLoader loader = new ParallelJsonDefinitionLoader(types, workers);
        return new ReloadCoordinator(
                RegistryHolder.GLOBAL, types, adapters, workers, () -> loader.loadMachinery(machinery), scripts);
    }

    public LoadReport reload() {
        return reload(() -> {});
    }

    public synchronized LoadReport reload(Runnable publishScripts) {
        if (loading) {
            return failure("Nested registry reload");
        }
        loading = true;
        try {
            DefinitionIRBundle merged = new DefinitionIRBundle.Builder()
                    .add(json.get())
                    .add(scripts.get())
                    .build();
            if (!merged.report.valid()) {
                return merged.report;
            }
            RegistrySnapshot next = compiler.compile(merged);
            if (next.report.valid()) {
                holder.swap(next, publishScripts);
            }
            return next.report;
        } catch (RuntimeException | LinkageError e) {
            return failure(e.toString());
        } finally {
            loading = false;
        }
    }

    public static LoadReport failure(String message) {
        LoadReport.Builder report = new LoadReport.Builder();
        report.error("mm-reload", "$", message);
        return report.build();
    }
}
