package com.shiver.mmceu.core.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;

import com.shiver.mmceu.core.registry.ReloadPolicy;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import java.io.File;
import java.util.Locale;

/** Domain settings share Forge's existing mmceu.cfg. Only the mod bootstrap installs a global instance. */
public final class MMCEUConfig {
    public static volatile MMCEUConfig current = new MMCEUConfig();
    public final ServerConfig server = new ServerConfig();
    public final RuntimeConfig runtime = new RuntimeConfig();
    public final ClientConfig client = new ClientConfig();
    public final PreviewConfig preview = new PreviewConfig();
    public final TopConfig top = new TopConfig();
    public final CompatConfig compat = new CompatConfig();
    private Configuration file;

    public static final class ServerConfig {
        public boolean enableDurationMultiplier = true;
        public int perfTopN = 10;
        public int commandPermission = 2;
        public boolean resetCasingColorOnUnform = true;
        public boolean outputHatchAutoPush = true;
        public int itemOutputPushInterval = 10;
        public int energyOutputPushInterval = 1;
        public boolean controllerComparatorOutput = true;
    }
    public static final class RuntimeConfig {
        public int workers = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
        public int commitBudgetNanos = 1500000, structureCellsPerTick = 2048, assemblyBlocksPerTick = 128;
        public ReloadPolicy reloadPolicy = ReloadPolicy.MIGRATE_IF_COMPATIBLE;
    }
    public static final class ClientConfig {
        public int lod0Distance = 48, lod1Distance = 112, lod1Hz = 20;
        public boolean asyncControllerModelRender;
        public int generalCasingColor = 0xFFFFFF;
    }
    public static final class PreviewConfig {
        public int snapshotsPerFrame = 12, uploadMiB = 6;
        public float worldPreviewGhostAlpha = .6f;
        public boolean previewDisableFbo = false;
        public boolean worldPreviewFakeLighting = true;
        public boolean worldPreviewShowErrorOverlays = true;
        public boolean worldPreviewShowBoundingBox = true;
        public boolean worldPreviewAutoFollowLayer = false;
        public boolean worldPreviewRequireToolForScroll = false;
        public int previewMaxTesrPerFrame = 256;
        public int previewVramBudgetMB = 256;
        public int worldPreviewMaxTesrPerFrame = 128;
    }
    public static final class CompatConfig {
        public boolean readLegacyConfigDirectory = true;
    }
    private MMCEUConfig() {}
    public MMCEUConfig(File path) { this(independent(path)); }

    // Forge 1.12's File constructor reads the launcher's game directory before opening the file.
    // Use the same Forge parser without injecting a fake game directory into global FML state.
    private static Configuration independent(File path) {
        Configuration config = new Configuration();
        try {
            java.lang.reflect.Field target = Configuration.class.getDeclaredField("file");
            target.setAccessible(true);
            target.set(config, path.getAbsoluteFile());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Cannot bind Forge configuration to " + path, failure);
        }
        config.load();
        return config;
    }

    public MMCEUConfig(Configuration config) {
        file = config;
        sync(true);
    }
    public Path inputDirectory(Path directory) {
        Path legacy = directory.getParent().resolveSibling("modularmachinery").resolve(directory.getFileName());
        if (!compat.readLegacyConfigDirectory || !Files.isDirectory(legacy)) return directory;
        try (java.util.stream.Stream<Path> files = Files.walk(directory)) {
            return files.anyMatch(p -> Files.isRegularFile(p) && p.toString().endsWith(".json")) ? directory : legacy;
        } catch (IOException failure) {
            throw new java.io.UncheckedIOException(failure);
        }
    }

    public void save() { sync(false); file.save(); }

    private int number(boolean load, String group, String key, int value, int low, int high) {
        Property property = file.get(group, key, value, "Range " + low + ".." + high);
        long result = value;
        if (load) {
            try { result = Long.parseLong(property.getString().trim()); }
            catch (NumberFormatException ignored) { /* use default */ }
        }
        int bounded = (int) Math.max(low, Math.min(high, result));
        if (!Integer.toString(bounded).equals(property.getString())) property.set(bounded);
        return bounded;
    }
    private boolean flag(boolean load, String group, String key, boolean value) {
        Property p = file.get(group, key, value);
        boolean next = load ? p.getBoolean(value) : value;
        if (!Boolean.toString(next).equals(p.getString())) p.set(next);
        return next;
    }

    public static final class TopConfig {
        private static final String CATEGORY = "display.theoneprobe";
        public int recipeProgressBarFilledColor = 0xCC54FF9F;
        public int recipeProgressBarAlternateFilledColor = 0xCC4EEE94;
        public int recipeProgressBarBorderColor = 0xCC43CD80;
        public int recipeProgressBarBackgroundColor = 0xFF000000;
        public int failureProgressBarFilledColor = 0xCCFF6347;
        public int failureProgressBarAlternateFilledColor = 0xCCFF4500;
        public int failureProgressBarBorderColor = 0xCCFF6347;
        public boolean showRecipeProgressBarDecimalPoints = true;
        public boolean showParallelControllerInfo = true;
    }

    private int topColor(boolean load, String key, int value) {
        Property property = file.get(TopConfig.CATEGORY, key, String.format(Locale.ROOT, "%08X", value));
        if (load) {
            String raw = property.getString().trim().replaceFirst("^(#|0[xX])", "");
            if (raw.matches("[0-9a-fA-F]{1,8}")) value = Integer.parseUnsignedInt(raw, 16);
        }
        String hex = String.format(Locale.ROOT, "%08X", value);
        if (!hex.equals(property.getString())) property.set(hex);
        return value;
    }

    private void syncTop(boolean load) {
        top.recipeProgressBarFilledColor = topColor(load,
                "RECIPE_PROGRESSBAR_FILLED_COLOR", top.recipeProgressBarFilledColor);
        top.recipeProgressBarAlternateFilledColor = topColor(load,
                "RECIPE_PROGRESSBAR_ALTERNATE_FILLED_COLOR", top.recipeProgressBarAlternateFilledColor);
        top.recipeProgressBarBorderColor = topColor(load,
                "RECIPE_PROGRESSBAR_BORDER_COLOR", top.recipeProgressBarBorderColor);
        top.recipeProgressBarBackgroundColor = topColor(load,
                "RECIPE_PROGRESSBAR_BACKGROUND_COLOR", top.recipeProgressBarBackgroundColor);
        top.failureProgressBarFilledColor = topColor(load,
                "FAILURE_PROGRESSBAR_FILLED_COLOR", top.failureProgressBarFilledColor);
        top.failureProgressBarAlternateFilledColor = topColor(load,
                "FAILURE_PROGRESSBAR_ALTERNATE_FILLED_COLOR", top.failureProgressBarAlternateFilledColor);
        top.failureProgressBarBorderColor = topColor(load,
                "FAILURE_PROGRESSBAR_BORDER_COLOR", top.failureProgressBarBorderColor);
        top.showRecipeProgressBarDecimalPoints = flag(load, TopConfig.CATEGORY,
                "SHOW_RECIPE_PROGRESSBAR_DECIMAL_POINTS", top.showRecipeProgressBarDecimalPoints);
        top.showParallelControllerInfo = flag(load, TopConfig.CATEGORY,
                "SHOW_PARALLEL_CONTROLLER_INFO", top.showParallelControllerInfo);
    }

    private void sync(boolean load) {
        syncTop(load);
        server.enableDurationMultiplier = flag(load, "server", "enableDurationMultiplier", server.enableDurationMultiplier);
        server.perfTopN = number(load, "server", "perfTopN", server.perfTopN, 1, 100);
        server.commandPermission = number(load, "server", "commandPermission", server.commandPermission, 0, 4);
        server.resetCasingColorOnUnform = flag(load, "server", "resetCasingColorOnUnform", server.resetCasingColorOnUnform);
        server.outputHatchAutoPush = flag(load, "server", "outputHatchAutoPush", server.outputHatchAutoPush);
        server.itemOutputPushInterval = number(load, "server", "itemOutputPushInterval", server.itemOutputPushInterval, 1, 1200);
        server.energyOutputPushInterval = number(load, "server", "energyOutputPushInterval", server.energyOutputPushInterval, 1, 1200);
        server.controllerComparatorOutput = flag(load, "server", "controllerComparatorOutput", server.controllerComparatorOutput);
        runtime.workers = number(load, "runtime", "workers", runtime.workers, 1, 64);
        runtime.commitBudgetNanos = number(load, "runtime", "commitBudgetNanos", runtime.commitBudgetNanos, 10000, 50000000);
        runtime.structureCellsPerTick = number(load, "runtime", "structureCellsPerTick", runtime.structureCellsPerTick, 1, 1048576);
        runtime.assemblyBlocksPerTick = number(load, "runtime", "assemblyBlocksPerTick", runtime.assemblyBlocksPerTick, 1, 4096);
        Property policy = file.get("runtime", "reloadPolicy", runtime.reloadPolicy.name());
        if (load) {
            try { runtime.reloadPolicy = ReloadPolicy.valueOf(policy.getString().trim().toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ignored) { runtime.reloadPolicy = ReloadPolicy.MIGRATE_IF_COMPATIBLE; }
        }
        if (!policy.getString().equals(runtime.reloadPolicy.name())) policy.set(runtime.reloadPolicy.name());
        client.lod0Distance = number(load, "client", "lod0Distance", client.lod0Distance, 1, 511);
        client.lod1Distance = number(load, "client", "lod1Distance", client.lod1Distance, client.lod0Distance + 1, 512);
        client.lod1Hz = number(load, "client", "lod1Hz", client.lod1Hz, 1, 60);
        preview.snapshotsPerFrame = number(load, "preview", "snapshotsPerFrame", preview.snapshotsPerFrame, 1, 256);
        preview.uploadMiB = number(load, "preview", "uploadMiB", preview.uploadMiB, 1, 128);
        client.asyncControllerModelRender = flag(load, "client", "async-controller-model-render", client.asyncControllerModelRender);
        preview.previewDisableFbo = flag(load, "client", "preview-disable-fbo", preview.previewDisableFbo);
        preview.worldPreviewFakeLighting = flag(load, "client", "world-preview-fake-lighting", preview.worldPreviewFakeLighting);
        preview.worldPreviewShowErrorOverlays = flag(load, "client", "world-preview-show-error-overlays", preview.worldPreviewShowErrorOverlays);
        preview.worldPreviewShowBoundingBox = flag(load, "client", "world-preview-show-bounding-box", preview.worldPreviewShowBoundingBox);
        preview.worldPreviewAutoFollowLayer = flag(load, "client", "world-preview-auto-follow-layer", preview.worldPreviewAutoFollowLayer);
        preview.worldPreviewRequireToolForScroll = flag(load, "client", "world-preview-require-tool-for-scroll", preview.worldPreviewRequireToolForScroll);
        preview.previewMaxTesrPerFrame = number(load, "client", "preview-max-tesr-per-frame", preview.previewMaxTesrPerFrame, 16, 4096);
        preview.previewVramBudgetMB = number(load, "client", "preview-vram-budget-mb", preview.previewVramBudgetMB, 32, 2048);
        preview.worldPreviewMaxTesrPerFrame = number(load, "client", "world-preview-max-tesr-per-frame", preview.worldPreviewMaxTesrPerFrame, 0, 4096);
        Property alpha = file.get("client", "world-preview-ghost-alpha", .6);
        double opacity = load ? alpha.getDouble(.6) : preview.worldPreviewGhostAlpha;
        preview.worldPreviewGhostAlpha = Double.isFinite(opacity) ? (float) Math.max(.15, Math.min(1, opacity)) : .6f;
        alpha.set(Float.toString(preview.worldPreviewGhostAlpha));
        Property casingColor = file.get("general", "general-casing-color", "FFFFFF",
                "Defines the default color for machine casings as items or blocks. (Hex color without alpha)");
        if (load) {
            String raw = casingColor.getString().trim().replaceFirst("^(#|0[xX])", "");
            try {
                int parsed = Integer.parseInt(raw, 16);
                client.generalCasingColor = (parsed & 0xff000000) == 0 ? parsed : 0xFFFFFF;
            } catch (NumberFormatException ignored) {
                client.generalCasingColor = 0xFFFFFF;
            }
        }
        String colorHex = String.format(Locale.ROOT, "%06X", client.generalCasingColor & 0xFFFFFF);
        if (!colorHex.equalsIgnoreCase(casingColor.getString().trim())) casingColor.set(colorHex);
        boolean legacy = file.get("general", "read-legacy-config-directory", true).getBoolean(true);
        compat.readLegacyConfigDirectory = flag(load, "compat", "readLegacyConfigDirectory",
                load ? legacy : compat.readLegacyConfigDirectory);
    }
}
