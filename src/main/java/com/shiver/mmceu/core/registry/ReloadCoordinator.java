package com.shiver.mmceu.core.registry;

import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.machine.BlockController;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.LoadDiagnostic;
import com.shiver.mmceu.recipe.loader.LoadReport;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.util.ResourceLocation;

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
            DefinitionIRBundle files = json.get(), scripted = scripts.get();
            if (!scripted.report.valid()) return scripted.report;
            DefinitionIRBundle merged =
                    new DefinitionIRBundle.Builder().add(files).add(scripted).build();
            RegistrySnapshot next = compiler.compile(merged);
            if (!next.report.valid() && !next.machines.isEmpty()) {
                next = recoverFiles(files, scripted, next);
            }
            if (next.report.valid()) {
                if (holder == RegistryHolder.GLOBAL && ModContent.controllersLocked()) {
                    LoadReport check =
                            checkControllers(holder.current(), next, ModContent.DEDICATED_CONTROLLER_MAP.keySet());
                    if (!check.valid()) return check;
                }
                holder.swap(next, publishScripts);
            }
            return next.report;
        } catch (RuntimeException | LinkageError e) {
            return failure(e.toString());
        } finally {
            loading = false;
        }
    }

    static LoadReport checkControllers(RegistrySnapshot live, RegistrySnapshot next, Set<ResourceLocation> registered) {
        LoadReport.Builder report = new LoadReport.Builder();
        report.add(next.report);
        for (var machine : next.machines.values()) {
            var meta = machine.meta;
            for (boolean factory : new boolean[] {false, true}) {
                if (!meta.supportsController(factory)) continue;
                ResourceLocation block = BlockController.registryId(meta.id, factory);
                if (!registered.contains(block)) {
                    report.error(
                            meta.id.toString(),
                            "$",
                            "Missing dedicated controller " + block
                                    + ". Declare the machine and controller type before block registration, then restart both client and server.");
                }
            }
        }
        if (live != null) {
            for (var machine : live.machines.values()) {
                var meta = machine.meta;
                var replacement = next.machines.get(meta.id);
                if (replacement == null
                        || meta.supportsController(false) != replacement.meta.supportsController(false)
                        || meta.supportsController(true) != replacement.meta.supportsController(true)) {
                    report.error(
                            meta.id.toString(),
                            "$",
                            "Changing registered controller types or removing a machine requires a client and server restart.");
                }
            }
        }
        return report.build();
    }

    // Only file-local errors and references to unavailable machines can be isolated.
    // Keep the compiler strict for /mm-syntax and for unrelated script errors.
    private RegistrySnapshot recoverFiles(
            DefinitionIRBundle files, DefinitionIRBundle scripted, RegistrySnapshot failed) {
        DefinitionIRBundle.Builder good = new DefinitionIRBundle.Builder();
        boolean retry = false;
        for (var d : files.report.diagnostics) {
            if (d.severity == LoadDiagnostic.Severity.ERROR) {
                if (!d.sourceLocation.endsWith(".json")) return failed;
                retry = true;
            }
            good.report.warning(d.sourceLocation, d.jsonPath, d.message);
        }
        Set<String> paths = new HashSet<>();
        files.machines.forEach(m -> paths.add(m.sourceLocation));
        Set<String> rejected = new HashSet<>();
        for (var d : failed.report.diagnostics) {
            if (d.severity == LoadDiagnostic.Severity.ERROR
                    && paths.contains(d.sourceLocation)
                    && ("$.parts".equals(d.jsonPath) || "$.registryname".equals(d.jsonPath))) {
                rejected.add(d.sourceLocation);
                good.report.warning(d.sourceLocation, d.jsonPath, d.message);
                retry = true;
            }
        }
        Set<ResourceLocation> ids = new HashSet<>();
        for (var m : files.machines) {
            if (!rejected.contains(m.sourceLocation)) {
                ids.add(m.meta.id);
                good.add(m);
            }
        }
        scripted.machines.forEach(m -> {
            ids.add(m.meta.id);
            good.add(m);
        });
        scripted.machinePatches.forEach(good::add);
        good.report.add(scripted.report);
        for (var r : scripted.recipes) {
            if (ids.contains(r.machineId)) good.add(r);
            else {
                good.report.warning(
                        r.sourceLocation, "$.machine", "Skipping recipe for missing machine " + r.machineId);
                retry = true;
            }
        }
        for (var b : scripted.adapters) {
            if (ids.contains(b.machineId) && (ids.contains(b.sourceId) || compiler.hasAdapter(b.sourceId))) {
                good.add(b);
            } else {
                good.report.warning(
                        b.sourceLocation,
                        "$.adapter",
                        "Skipping unavailable binding " + b.sourceId + " -> " + b.machineId);
                retry = true;
            }
        }
        return retry && !ids.isEmpty() ? compiler.compile(good.build()) : failed;
    }

    public static LoadReport failure(String message) {
        LoadReport.Builder report = new LoadReport.Builder();
        report.error("mm-reload", "$", message);
        return report.build();
    }
}
