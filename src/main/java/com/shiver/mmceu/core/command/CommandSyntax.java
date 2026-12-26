package com.shiver.mmceu.core.command;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.LoadDiagnostic;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentTranslation;

public final class CommandSyntax extends CommandBase {
    private static final int MAX_REPORTED_DIAGNOSTICS = 12;

    private final Path machineryDir;
    private final AdapterRegistry adapters;
    private final Supplier<DefinitionIRBundle> scriptSupplier;

    public CommandSyntax() {
        this(Paths.get("config", MMCEUConstants.MODID, "machinery"), () -> new DefinitionIRBundle.Builder().build());
    }

    public CommandSyntax(Path machineryDir) {
        this(machineryDir, () -> new DefinitionIRBundle.Builder().build());
    }

    public CommandSyntax(Path machineryDir, Supplier<DefinitionIRBundle> scriptSupplier) {
        this(machineryDir, scriptSupplier, new AdapterRegistry());
    }

    public CommandSyntax(Path machineryDir, Supplier<DefinitionIRBundle> scriptSupplier, AdapterRegistry adapters) {
        this.adapters = adapters;
        this.machineryDir = machineryDir;
        this.scriptSupplier = scriptSupplier == null ? () -> new DefinitionIRBundle.Builder().build() : scriptSupplier;
    }

    public static final class ValidationResult {
        public final int machines;
        public final int recipes;
        public final int errors;
        public final int warnings;
        public final List<String> diagnostics;

        public ValidationResult(int machines, int recipes, int errors, int warnings, List<String> diagnostics) {
            this.machines = machines;
            this.recipes = recipes;
            this.errors = errors;
            this.warnings = warnings;
            this.diagnostics = Collections.unmodifiableList(new ArrayList<>(diagnostics));
        }

        public boolean valid() {
            return errors == 0;
        }
    }

    public static ValidationResult validate(ResourceTypeRegistry types, Path machineryDir) {
        return validate(types, machineryDir, () -> new DefinitionIRBundle.Builder().build());
    }

    public static ValidationResult validate(
            ResourceTypeRegistry types, Path machineryDir, Supplier<DefinitionIRBundle> scriptSupplier) {
        return validate(types, machineryDir, scriptSupplier, new AdapterRegistry(), null);
    }

    private static ValidationResult validate(
            ResourceTypeRegistry types,
            Path machineryDir,
            Supplier<DefinitionIRBundle> scriptSupplier,
            AdapterRegistry adapters,
            ICommandSender sender) {
        List<String> diagnostics = new ArrayList<>();
        int errors = 0;
        int warnings = 0;
        int machineCount = 0;
        int recipeCount = 0;

        if (sender != null) sender.sendMessage(new TextComponentTranslation("command.mmceu.syntax.machines"));
        try {
            DefinitionIRBundle jsonBundle = new ParallelJsonDefinitionLoader(types, 2).loadMachinery(machineryDir);
            DefinitionIRBundle ctBundle = scriptSupplier == null ? null : scriptSupplier.get();
            DefinitionIRBundle.Builder merged = new DefinitionIRBundle.Builder().add(jsonBundle);
            if (ctBundle != null) {
                merged.add(ctBundle);
            }
            DefinitionIRBundle bundle = merged.build();
            machineCount = bundle.machines.size();
            recipeCount = bundle.recipes.size() + bundle.adapters.size();
            var compiler = new com.shiver.mmceu.core.registry.RegistrySnapshotCompiler(types, adapters, 2);
            if (sender != null) {
                DefinitionIRBundle.Builder definitions = new DefinitionIRBundle.Builder();
                bundle.machines.forEach(definitions::add);
                bundle.machinePatches.forEach(definitions::add);
                definitions.report.add(jsonBundle.report);
                var checked = compiler.compile(definitions.build());
                sender.sendMessage(new TextComponentTranslation(
                        "command.mmceu.syntax.machine_result", checked.machines.size(), checked.report.errors));
                sender.sendMessage(new TextComponentTranslation(
                        "command.mmceu.syntax.recipes", bundle.recipes.size(), bundle.adapters.size()));
            }
            var report = compiler.compile(bundle).report;
            errors += report.errors;
            warnings += report.warnings;
            for (LoadDiagnostic d : report.diagnostics) {
                diagnostics.add(d.toString());
            }
        } catch (RuntimeException ex) {
            errors++;
            diagnostics.add("ERROR I/O: " + ex.getMessage());
        }

        return new ValidationResult(machineCount, recipeCount, errors, warnings, diagnostics);
    }

    @Override
    public String getName() {
        return "mm-syntax";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "command.mmceu.syntax.usage";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return MMCEUConfig.current.server.commandPermission;
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
        ValidationResult result = validate(ResourceTypeRegistry.GLOBAL, machineryDir, scriptSupplier, adapters, sender);
        sender.sendMessage(new TextComponentTranslation(
                result.valid() ? "command.mmceu.syntax.ok" : "command.mmceu.syntax.failed",
                result.machines,
                result.recipes,
                result.errors,
                result.warnings));
        int limit = Math.min(result.diagnostics.size(), MAX_REPORTED_DIAGNOSTICS);
        for (int i = 0; i < limit; i++) {
            sender.sendMessage(
                    new TextComponentTranslation("command.mmceu.syntax.diagnostic", result.diagnostics.get(i)));
        }
    }
}
