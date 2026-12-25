package com.shiver.mmceu.core.command;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchJsonLoader;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.recipe.loader.LoadDiagnostic;
import com.shiver.mmceu.recipe.loader.ParallelJsonDefinitionLoader;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentTranslation;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * {@code /mm-syntax} (and {@code /mmceu syntax}) — validates JSON syntax and schema fields
 * across {@code machinery/}, {@code recipes/}, and {@code hatches/} without publishing a reload.
 */
public final class CommandSyntax extends CommandBase {
    private static final int MAX_REPORTED_DIAGNOSTICS = 12;

    private final Path machineryDir;
    private final Path recipesDir;
    private final Path hatchesDir;

    public CommandSyntax() {
        this(Paths.get("config", MMCEUConstants.MODID, "machinery"),
                Paths.get("config", MMCEUConstants.MODID, "recipes"),
                Paths.get("config", MMCEUConstants.MODID, "hatches"));
    }

    public CommandSyntax(Path machineryDir, Path recipesDir, Path hatchesDir) {
        this.machineryDir = machineryDir;
        this.recipesDir = recipesDir;
        this.hatchesDir = hatchesDir;
    }

    public static final class ValidationResult {
        public final int machines;
        public final int recipes;
        public final int hatches;
        public final int errors;
        public final int warnings;
        public final List<String> diagnostics;

        public ValidationResult(int machines, int recipes, int hatches, int errors, int warnings, List<String> diagnostics) {
            this.machines = machines;
            this.recipes = recipes;
            this.hatches = hatches;
            this.errors = errors;
            this.warnings = warnings;
            this.diagnostics = Collections.unmodifiableList(new ArrayList<>(diagnostics));
        }

        public boolean valid() { return errors == 0; }
    }

    public static ValidationResult validate(ResourceTypeRegistry types, Path machineryDir, Path recipesDir, Path hatchesDir) {
        List<String> diagnostics = new ArrayList<>();
        int errors = 0;
        int warnings = 0;
        int machineCount = 0;
        int recipeCount = 0;
        int hatchCount = 0;

        Path effectiveMachinery = MMCEUConfig.current.inputDirectory(machineryDir);
        Path effectiveRecipes = MMCEUConfig.current.inputDirectory(recipesDir);

        try {
            DefinitionIRBundle bundle = new ParallelJsonDefinitionLoader(types, 2)
                    .loadDirectories(effectiveMachinery, effectiveRecipes);
            machineCount = bundle.machines.size();
            recipeCount = bundle.recipes.size();
            errors += bundle.report.errors;
            warnings += bundle.report.warnings;
            for (LoadDiagnostic d : bundle.report.diagnostics) {
                diagnostics.add(d.toString());
            }
        } catch (RuntimeException ex) {
            errors++;
            diagnostics.add("ERROR I/O: " + ex.getMessage());
        }

        if (hatchesDir != null && Files.isDirectory(hatchesDir)) {
            HatchRegistry temp = new HatchRegistry();
            try (Stream<Path> stream = Files.list(hatchesDir)) {
                List<Path> files = stream.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".json"))
                        .sorted()
                        .collect(Collectors.toList());
                for (Path file : files) {
                    try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                        HatchJsonLoader.load(reader, temp);
                        hatchCount++;
                    } catch (IllegalArgumentException | IOException ex) {
                        errors++;
                        diagnostics.add("ERROR " + file.getFileName() + ": " + ex.getMessage());
                    }
                }
            } catch (IOException ex) {
                errors++;
                diagnostics.add("ERROR hatches/: " + ex.getMessage());
            }
        }

        return new ValidationResult(machineCount, recipeCount, hatchCount, errors, warnings, diagnostics);
    }

    @Override public String getName() { return "mm-syntax"; }
    @Override public String getUsage(ICommandSender sender) { return "command.mmceu.syntax.usage"; }
    @Override public int getRequiredPermissionLevel() { return MMCEUConfig.current.server.commandPermission; }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) {
        ValidationResult result = validate(ResourceTypeRegistry.GLOBAL, machineryDir, recipesDir, hatchesDir);
        sender.sendMessage(new TextComponentTranslation(
                result.valid() ? "command.mmceu.syntax.ok" : "command.mmceu.syntax.failed",
                result.machines, result.recipes, result.hatches, result.errors, result.warnings));
        int limit = Math.min(result.diagnostics.size(), MAX_REPORTED_DIAGNOSTICS);
        for (int i = 0; i < limit; i++) {
            sender.sendMessage(new TextComponentTranslation("command.mmceu.syntax.diagnostic", result.diagnostics.get(i)));
        }
    }
}
