package com.shiver.mmceu;

import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.compat.adapter.BuiltinAdapterPlugin;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.ZenUtilsReloadBridge;
import com.shiver.mmceu.core.MMCEUGuiHandler;
import com.shiver.mmceu.core.block.HatchTileFix;
import com.shiver.mmceu.core.block.ModContent;
import com.shiver.mmceu.core.command.CommandReload;
import com.shiver.mmceu.core.command.MMCEUCommands;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.network.PktAssemblyRequest;
import com.shiver.mmceu.core.registry.*;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.machine.ControllerWorld;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import com.shiver.mmceu.structure.validation.StructureEventHook;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.util.datafix.FixTypes;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.*;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Mod(
        modid = MMCEUConstants.MODID,
        name = MMCEUConstants.NAME,
        version = Tags.VERSION,
        dependencies = "required-after:forge@[14.21.0.2371,);" + "after:crafttweaker@[4.0.4,);"
                + "before:astralsorcery;"
                + "after:zenutils@[1.12.8,);"
                + "after:jei@[4.13.1.222,);"
                + "after:appliedenergistics2@[rv6-stable-7,);"
                + "after:fluxnetworks@[4.1.0,);"
                + "after:tconstruct@[1.12.2-2.12.0.157,);"
                + "after:enderio;"
                + "after:endertweaker;"
                + "after:thermalexpansion@[5.5.0,);",
        acceptedMinecraftVersions = "[1.12, 1.13)",
        acceptableRemoteVersions = "[2.1.0, 2.4.0)")
public final class MMCEUMod {
    public static final Logger LOG = LogManager.getLogger(MMCEUConstants.MODID);
    public static Path machineryDir = java.nio.file.Paths.get("config", MMCEUConstants.MODID, "machinery");

    static {
        FluidRegistry.enableUniversalBucket();
    }

    @Mod.Instance(MMCEUConstants.MODID)
    public static MMCEUMod instance;

    @SidedProxy(clientSide = "com.shiver.mmceu.MMCEUClientProxy", serverSide = "com.shiver.mmceu.MMCEUCommonProxy")
    public static MMCEUCommonProxy proxy;

    private CompatPluginManager plugins;
    private ReloadCoordinator reload;
    private CommandReload command;
    private com.shiver.mmceu.core.command.CommandSyntax syntaxCommand;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) throws IOException {
        event.getModMetadata().version = Tags.VERSION;
        Path config = event.getModConfigurationDirectory().toPath();
        Path root = config.resolve(MMCEUConstants.MODID);
        Path configFile = Files.createDirectories(root).resolve("mmceu.cfg");
        MMCEUConfig.current = new MMCEUConfig(configFile.toFile());
        MMCEUConfig.current.save();
        Path machines = machineryDir = Files.createDirectories(root.resolve("machinery"));
        ResourceTypeRegistry types = ResourceTypeRegistry.GLOBAL;
        HatchRegistry hatches = HatchRegistry.GLOBAL;
        BuiltinResources.registerAll(types);
        BuiltinHatches.registerAll(hatches);
        plugins = new CompatPluginManager().registerDefaults();
        plugins.load(types, hatches);
        FMLCommonHandler.instance()
                .getDataFixer()
                .init(MMCEUConstants.MODID, 1)
                .registerFix(FixTypes.BLOCK_ENTITY, new HatchTileFix());
        plugins.failures().forEach((id, error) -> LOG.error("Cannot initialize " + id, error));
        boolean ct = Loader.isModLoaded("crafttweaker");
        java.util.function.Supplier<DefinitionIRBundle> ctSupplier =
                ct ? Scripts.supplier() : () -> new DefinitionIRBundle.Builder().build();
        ModContent.discoverDedicatedControllers(machines);
        MinecraftForge.EVENT_BUS.register(new ModContent(plugins));
        MMCEUNetwork.register(Loader.isModLoaded("appliedenergistics2"), Loader.isModLoaded("astralsorcery"));
        AdapterRegistry adapters = new AdapterRegistry();
        new BuiltinAdapterPlugin().register(adapters, types);
        syntaxCommand = new com.shiver.mmceu.core.command.CommandSyntax(machines, ctSupplier, adapters);
        reload = ReloadCoordinator.forMachinery(types, adapters, machines, ctSupplier);
        command = ct ? Scripts.install(reload) : new CommandReload(sender -> reload.reload());
        proxy.preInit(plugins);
    }

    private static final class Scripts {
        static java.util.function.Supplier<DefinitionIRBundle> supplier() {
            return CraftTweakerIRBridge.GLOBAL::snapshot;
        }

        static CommandReload install(ReloadCoordinator reload) {
            com.shiver.mmceu.hatch.behavior.UpgradeBehavior.setDefaultUpgradeValidator(
                    com.shiver.mmceu.compat.crafttweaker.upgrade.RegistryUpgrade::isUpgradeItem);
            com.shiver.mmceu.machine.BlockController.setDriverFactory(CraftTweakerIRBridge.GLOBAL::driver);
            ZenUtilsReloadBridge bridge = new ZenUtilsReloadBridge(CraftTweakerIRBridge.GLOBAL, reload);
            bridge.install();
            return new CommandReload(bridge::reload);
        }
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        NetworkRegistry.INSTANCE.registerGuiHandler(this, new MMCEUGuiHandler());
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit();
    }

    public synchronized void ensureInitialLoad() {
        if (RegistryHolder.GLOBAL.current() == null && reload != null) {
            CommandReload.report(null, reload.reload());
        }
    }

    @Mod.EventHandler
    public void loadComplete(FMLLoadCompleteEvent event) {
        ensureInitialLoad();
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        MMCEUCommands.register(
                event,
                Loader.isModLoaded("zenutils") && Loader.isModLoaded("crafttweaker") ? command : null,
                syntaxCommand != null ? syntaxCommand : new com.shiver.mmceu.core.command.CommandSyntax());
        ensureInitialLoad();
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent event) {
        PktAssemblyRequest.stopAll();
        ControllerWorld.stopAll();
        StructureEventHook.stopAll();
    }
}
