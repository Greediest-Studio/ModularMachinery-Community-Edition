/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.common.data;

import hellfirepvp.modularmachinery.ModularMachinery;
import hellfirepvp.modularmachinery.client.util.EnergyDisplayUtil;
import hellfirepvp.modularmachinery.common.base.Mods;
import hellfirepvp.modularmachinery.common.block.prop.EnergyHatchData;
import hellfirepvp.modularmachinery.common.block.prop.FluidHatchSize;
import hellfirepvp.modularmachinery.common.block.prop.ParallelControllerData;
import hellfirepvp.modularmachinery.common.block.prop.UpgradeBusData;
import hellfirepvp.modularmachinery.common.integration.ModIntegrationTOP;
import hellfirepvp.modularmachinery.common.machine.RecipeFailureActions;
import hellfirepvp.modularmachinery.common.tiles.base.TileMultiblockMachineController;
import ink.ikx.mmce.core.AssemblyConfig;
import kport.modularmagic.common.tile.TileManaProvider;
import net.minecraftforge.common.config.Configuration;

import java.io.File;

/**
 * This class is part of the Modular Machinery Mod
 * The complete source code for this mod can be found on github.
 * Class: Config
 * Created by HellFirePvP
 * Date: 26.06.2017 / 22:34
 */
public class Config {
    public static boolean readLegacyConfigDirectory          = true;
    public static boolean mocCompatibleMode                  = false;
    public static boolean onlyOneMachineController           = false;
    public static boolean disableMocDeprecatedTip            = false;
    public static boolean machineParallelizeEnabledByDefault = true;
    public static boolean recipeParallelizeEnabledByDefault  = true;
    public static boolean enableFluxNetworksIntegration      = true;
    public static boolean enableFactoryControllerByDefault   = false;
    public static boolean controllerOutputComparatorSignal   = true;
    public static boolean asyncControllerModelRender         = true;
    public static int     previewVramBudgetMB                = 256;
    public static int     previewMaxTesrPerFrame             = 256;
    public static boolean previewDisableFbo                  = false;
    public static float   worldPreviewGhostAlpha             = 0.60F;
    public static boolean worldPreviewFakeLighting           = true;
    public static boolean worldPreviewShowErrorOverlays      = true;
    public static boolean worldPreviewShowBoundingBox        = true;
    public static boolean worldPreviewAutoFollowLayer        = false;
    public static int     worldPreviewMaxTesrPerFrame        = 128;
    public static boolean worldPreviewRequireToolForScroll   = false;
    public static boolean enableDurationMultiplier           = true;
    public static int     machineColor;
    public static int     maxMachineParallelism              = 2048;
    public static int     defaultFactoryMaxThread            = 20;

    private static File          lastReadFile;
    private static Configuration lastReadConfig;

    public static void loadFrom(File file) {
        lastReadFile = file;
        lastReadConfig = new Configuration(file);

        load();

        if (lastReadConfig.hasChanged()) {
            lastReadConfig.save();
        }
    }

    private static void load() {
        readLegacyConfigDirectory = lastReadConfig.getBoolean("read-legacy-config-directory", "general", true,
                "Read machinery or recipes from config/modularmachinery when the corresponding mmceu folder has no JSON files. Restart to apply.");
        FluidHatchSize.loadFromConfig(lastReadConfig);
        EnergyHatchData.loadFromConfig(lastReadConfig);
        ParallelControllerData.loadFromConfig(lastReadConfig);
        UpgradeBusData.loadFromConfig(lastReadConfig);
        EnergyDisplayUtil.loadFromConfig(lastReadConfig);
        RecipeFailureActions.loadFromConfig(lastReadConfig);
        TileMultiblockMachineController.loadFromConfig(lastReadConfig);
        AssemblyConfig.loadFormConfig(lastReadConfig);
        if (Mods.TOP.isPresent()) {
            ModIntegrationTOP.loadFromConfig(lastReadConfig);
        }
        if (Mods.BOTANIA.isPresent()) {
            TileManaProvider.loadFromConfig(lastReadConfig);
        }

        String strColor = lastReadConfig.getString("general-casing-color", "general", "FFFFFF", "Defines the _default_ color for machine casings as items or blocks. (Hex color without alpha) Has to be defined both server and clientside!");
        int col = 0xff921e; //TODO uh
        try {
            col = Integer.parseInt(strColor, 16);
        } catch (Exception exc) {
            ModularMachinery.log.error("Machine-Casing color defined in the config is not a hex color: " + strColor);
            ModularMachinery.log.error("Using default color instead...");
        }

        // General
        machineColor = col;
        onlyOneMachineController = lastReadConfig.getBoolean("only-one-machine-controller", "general", false,
            "When enabled, Modules no longer register a separate controller for each machine, and the modular-controller-compatible-mode option is turned off.");
        enableDurationMultiplier = lastReadConfig.getBoolean("enable-duration-multiplier", "general", false,
            "If enabled, and the RecipeModifier modifies the recipe duration, certain requirements (e.g., energy) will change over time.");

        // Client
        asyncControllerModelRender = lastReadConfig.getBoolean("async-controller-model-render", "client", false,
            "(Experimental) Customizing the model with a multi-threaded rendering controller helps improve rendering performance, but puts more strain on the CPU and memory, and performs poorly on low-configuration devices.");
        previewVramBudgetMB = lastReadConfig.getInt("preview-vram-budget-mb", "client", 256, 32, 2048,
            "Maximum estimated GPU VBO memory (in MiB) kept by the JEI / Blueprint structure preview cache.");
        previewMaxTesrPerFrame = lastReadConfig.getInt("preview-max-tesr-per-frame", "client", 256, 16, 4096,
            "Maximum number of nearest TileEntitySpecialRenderers drawn per frame inside the structure preview.");
        previewDisableFbo = lastReadConfig.getBoolean("preview-disable-fbo", "client", false,
            "Disable offscreen FBO caching for structure preview (fallback for exotic shader packs or drivers).");
        worldPreviewGhostAlpha = lastReadConfig.getFloat("world-preview-ghost-alpha", "client", 0.60F, 0.15F, 1.0F,
            "Opacity of in-world ghost structure preview blocks (0.15 ~ 1.0; 1.0 uses opaque hologram rendering).");
        worldPreviewFakeLighting = lastReadConfig.getBoolean("world-preview-fake-lighting", "client", true,
            "If true, render in-world structure previews with uniform fullbright fake lighting; if false, tint with real-world ambient lightmap.");
        worldPreviewShowErrorOverlays = lastReadConfig.getBoolean("world-preview-show-error-overlays", "client", true,
            "Show colored verification overlays for wrong block (red), wrong state/orientation (orange), and wrong NBT (magenta).");
        worldPreviewShowBoundingBox = lastReadConfig.getBoolean("world-preview-show-bounding-box", "client", true,
            "Show overall structure bounding box wireframe and controller anchor highlight in world preview.");
        worldPreviewAutoFollowLayer = lastReadConfig.getBoolean("world-preview-auto-follow-layer", "client", false,
            "Automatically track the lowest incomplete Y-layer after placing a structure preview in the world.");
        worldPreviewMaxTesrPerFrame = lastReadConfig.getInt("world-preview-max-tesr-per-frame", "client", 128, 0, 4096,
            "Maximum number of nearest TileEntitySpecialRenderers drawn per frame for in-world structure preview.");
        worldPreviewRequireToolForScroll = lastReadConfig.getBoolean("world-preview-require-tool-for-scroll", "client", false,
            "If true, Alt/Ctrl + Scroll world preview adjustments only respond while holding a Machine Projector or bound Blueprint.");

        // Modular Controller Merge Support
        mocCompatibleMode = lastReadConfig.getBoolean(
            "modular-controller-compatible-mode", "general", false,
            "When enabled, the mod registers a controller block under the name modularcontroller to prevent incompatibility with older saves.");
        disableMocDeprecatedTip = lastReadConfig.getBoolean(
            "disable-moc-deprecated-tip", "general", false,
            "Disable the ModularController is deprecated tooltip.");

        // FluxNetworks Integration
        enableFluxNetworksIntegration = lastReadConfig.getBoolean("enable-fluxnetworks-integration", "general", true,
            "When enabled, allows you to use the flux network to transfer larger amounts of energy than 2147483647.");

        // Parallelize Feature
        machineParallelizeEnabledByDefault = lastReadConfig.getBoolean("machine-parallelize-enabled-bydefault",
            "parallel-controller", true, "Whether the machine parallel recipe processing is enabled by default.");
        recipeParallelizeEnabledByDefault = lastReadConfig.getBoolean("recipe-parallelize-enabled-bydefault",
            "parallel-controller", true, "Whether parallel recipe processing is enabled by default.");
        maxMachineParallelism = lastReadConfig.getInt("max-machine-parallelism", "parallel-controller",
            2048, 1, Integer.MAX_VALUE, "The default max number of parallelism for a machine.");

        // Factory System
        enableFactoryControllerByDefault = lastReadConfig.getBoolean("enable-factory-controller-bydefault",
            "factory-system", false, "If enabled, the mod will register the factory system controller for all machines by default.");
        defaultFactoryMaxThread = lastReadConfig.getInt("default-factory-max-thread", "factory-system",
            10, 1, 100,
            "Sets the maximum number of threads in the factory system by default.");
    }
}
