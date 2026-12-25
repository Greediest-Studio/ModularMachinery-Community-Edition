package com.shiver.mmceu.recipe.loader;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import net.minecraft.util.ResourceLocation;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.stream.Stream;

public final class ParallelJsonDefinitionLoader {
    private static final Gson GSON = new Gson();
    private final ResourceTypeRegistry types;
    private final int workers;

    public ParallelJsonDefinitionLoader(ResourceTypeRegistry types, int workers) {
        if (workers < 1) throw new IllegalArgumentException("Invalid worker count");
        this.types = types;
        this.workers = workers;
    }

    public DefinitionIRBundle load(Path root) { return load(root, null); }

    /** Fallback is selected per missing subtree. No implicit overlay of duplicate old files. */
    public DefinitionIRBundle load(Path root, Path fallback) {
        return loadDirectories(directory(root, fallback, "machinery"), directory(root, fallback, "recipes"));
    }

    public DefinitionIRBundle loadDirectories(Path machinery, Path recipes) {
        DefinitionIRBundle.Builder out = new DefinitionIRBundle.Builder();
        ExecutorService pool = new ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(workers * 4), new ThreadPoolExecutor.CallerRunsPolicy());
        try {
            Map<ResourceLocation, List<String>> modes = new HashMap<>();
            if (Files.notExists(machinery) && Files.notExists(recipes)) {
                out.report.error(machinery.toString(), "$", "No definition directories found");
                return out.build();
            }
            Map<String, List<String>> variables = Collections.unmodifiableMap(loadVariables(machinery, out));
            scan(pool, out, machinery, path -> !isVariableFile(machinery, path), (file, result) -> {
                MachineDefinitionIR ir = new MachineJsonParser(types, variables).parse(file.path, new JsonField("$", file.value));
                result.add(ir);
            });
            DefinitionIRBundle machines = out.build();
            for (MachineDefinitionIR m : machines.machines) modes.putIfAbsent(m.meta.id, m.meta.modes);
            RecipeJsonParser parser = new RecipeJsonParser(types, modes);
            scan(pool, out, recipes, path -> true, parser::parse);
            return out.build();
        } finally { pool.shutdown(); }
    }

    private static boolean isVariableFile(Path machineryRoot, Path file) {
        String fileName = file.getFileName().toString();
        if (fileName.endsWith(".var.json")) return true;
        Path rel = machineryRoot.relativize(file);
        for (int i = 0; i < rel.getNameCount() - 1; i++) {
            if ("variables".equalsIgnoreCase(rel.getName(i).toString())) return true;
        }
        return false;
    }

    private static Map<String, List<String>> loadVariables(Path machinery, DefinitionIRBundle.Builder out) {
        Map<String, List<String>> vars = new LinkedHashMap<>();
        // Load bundled default casing variables as defaults (user files override them).
        try (InputStream stream = ParallelJsonDefinitionLoader.class.getResourceAsStream(
                "/assets/mmceu/default_variables/casings.var.json")) {
            if (stream != null) {
                try (JsonReader reader = new JsonReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    reader.setLenient(false);
                    parseVariableElement(GSON.getAdapter(JsonElement.class).read(reader), vars);
                }
            }
        } catch (IOException | RuntimeException ignored) {}

        List<Path> candidates = new ArrayList<>();
        if (Files.isDirectory(machinery)) {
            try (Stream<Path> paths = Files.walk(machinery)) {
                paths.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json")
                                && isVariableFile(machinery, p))
                        .sorted(Comparator.comparing(p -> machinery.relativize(p).toString().replace('\\', '/')))
                        .forEach(candidates::add);
            } catch (IOException | UncheckedIOException ex) {
                out.report.warning(machinery.toString(), "$", "Failed to scan variables: " + ex);
            }
            Path siblingVars = machinery.getParent() == null ? null : machinery.getParent().resolve("variables");
            if (siblingVars != null && Files.isDirectory(siblingVars)) {
                try (Stream<Path> paths = Files.walk(siblingVars)) {
                    paths.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                            .sorted(Comparator.comparing(p -> siblingVars.relativize(p).toString().replace('\\', '/')))
                            .forEach(candidates::add);
                } catch (IOException | UncheckedIOException ex) {
                    out.report.warning(siblingVars.toString(), "$", "Failed to scan variables: " + ex);
                }
            }
        }
        for (Path path : candidates) {
            try (JsonReader reader = new JsonReader(Files.newBufferedReader(path, StandardCharsets.UTF_8))) {
                reader.setLenient(false);
                JsonElement element = GSON.getAdapter(JsonElement.class).read(reader);
                parseVariableElement(element, vars);
            } catch (IOException | RuntimeException ex) {
                out.report.warning(path.toAbsolutePath().normalize().toString(), "$", "Invalid variable file: " + ex);
            }
        }
        return vars;
    }

    private static void parseVariableElement(JsonElement element, Map<String, List<String>> out) {
        if (element == null || !element.isJsonObject()) return;
        JsonObject obj = element.getAsJsonObject();
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            List<String> values = new ArrayList<>();
            JsonElement val = entry.getValue();
            if (val.isJsonPrimitive() && val.getAsJsonPrimitive().isString()) {
                values.add(val.getAsString());
            } else if (val.isJsonArray()) {
                for (JsonElement item : val.getAsJsonArray()) {
                    if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
                        values.add(item.getAsString());
                    }
                }
            }
            if (!values.isEmpty()) out.put(entry.getKey(), Collections.unmodifiableList(values));
        }
    }

    private static Path directory(Path root, Path fallback, String name) {
        Path main = root.resolve(name);
        return fallback != null && Files.notExists(main) ? fallback.resolve(name) : main;
    }

    private void scan(ExecutorService pool, DefinitionIRBundle.Builder out, Path directory,
                      Predicate<Path> filter, BiConsumer<JsonField, DefinitionIRBundle.Builder> parse) {
        if (Files.notExists(directory)) {
            out.report.warning(directory.toString(), "$", "Directory missing");
            return;
        }
        if (!Files.isDirectory(directory)) {
            out.report.error(directory.toString(), "$", "Expected directory");
            return;
        }
        List<CompletableFuture<DefinitionIRBundle>> jobs = new ArrayList<>();
        try (Stream<Path> paths = Files.walk(directory)) {
            paths.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".json")
                            && filter.test(path))
                    .sorted(Comparator.comparing(p -> directory.relativize(p).toString().replace('\\', '/')))
                    .forEach(p -> jobs.add(CompletableFuture.supplyAsync(() -> read(p, parse), pool)));
        } catch (IOException | UncheckedIOException ex) {
            out.report.error(directory.toString(), "$", ex.toString());
        }
        for (CompletableFuture<DefinitionIRBundle> job : jobs) out.add(job.join());
    }

    private static DefinitionIRBundle read(Path path, BiConsumer<JsonField, DefinitionIRBundle.Builder> parse) {
        DefinitionIRBundle.Builder result = new DefinitionIRBundle.Builder();
        String file = path.toAbsolutePath().normalize().toString();
        try (JsonReader reader = new JsonReader(Files.newBufferedReader(path, StandardCharsets.UTF_8))) {
            try {
                reader.setLenient(false);
                JsonElement value = GSON.getAdapter(JsonElement.class).read(reader);
                if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("Trailing JSON content");
                parse.accept(new JsonField(file, value), result);
            } catch (JsonField.Invalid e) {
                result.report.error(file, e.path, e.getMessage());
            } catch (IOException | RuntimeException | LinkageError e) {
                result.report.error(file, reader.getPath(), e.toString());
            }
        } catch (IOException ex) {
            result.report.error(file, "$", ex.toString());
        }
        return result.build();
    }
}
