/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery;

import com.shiver.mmceu.Tags;
import com.shiver.mmceu.compat.CompatPluginManager;
import com.shiver.mmceu.core.network.MMCEUNetwork;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import github.kasuminova.mmce.common.concurrent.TaskExecutor;
import hellfirepvp.modularmachinery.common.CommonProxy;
import hellfirepvp.modularmachinery.common.base.Mods;
import hellfirepvp.modularmachinery.common.command.CommandGetBluePrint;
import hellfirepvp.modularmachinery.common.command.CommandHand;
import hellfirepvp.modularmachinery.common.command.CommandPerformanceReport;
import hellfirepvp.modularmachinery.common.command.CommandSyntax;
import com.shiver.mmceu.compat.adapter.BuiltinAdapterPlugin;
import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.core.command.CommandReload;
import com.shiver.mmceu.core.registry.ReloadCoordinator;
import com.shiver.mmceu.recipe.adapter.AdapterRegistry;
import com.shiver.mmceu.recipe.loader.DefinitionIRBundle;
import hellfirepvp.modularmachinery.common.integration.ModIntegrationCrafttweaker;
import kport.modularmagic.common.event.RegistrationEvent;
import net.minecraft.launchwrapper.Launch;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.SidedProxy;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLLoadCompleteEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.common.eventhandler.EventBus;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import org.apache.logging.log4j.Logger;

/**
 * This class is part of the Modular Machinery Mod
 * The complete source code for this mod can be found on Github.
 * Class: ModularMachinery
 * Created by HellFirePvP
 * Date: 26.06.2017 / 20:26
 */
@Mod(modid = ModularMachinery.MODID, name = ModularMachinery.NAME, version = ModularMachinery.VERSION,
        dependencies = "required-after:forge@[14.21.0.2371,);" +
                "required-after:crafttweaker@[4.0.4,);" +
                "after:zenutils@[1.12.8,);" +
                "after:jei@[4.13.1.222,);" +
                "after:gregtech@[2.7.4-beta,);" +
                "after:appliedenergistics2@[rv6-stable-7,);" +
                "after:fluxnetworks@[4.1.0,);" +
                "after:tconstruct@[1.12.2-2.12.0.157,);" +
                "after:enderio;" +
                "after:endertweaker;" +
                "after:thermalexpansion@[5.5.0,);",
        acceptedMinecraftVersions = "[1.12, 1.13)",
        acceptableRemoteVersions = "[2.1.0, 2.4.0)"
)
public class ModularMachinery {

    public static final String               MODID           = "mmceu";
    public static final String               NAME            = "MMCEU";
    public static final String               VERSION         = Tags.VERSION;
    public static final String               CLIENT_PROXY    = "hellfirepvp.modularmachinery.client.ClientProxy";
    public static final String               COMMON_PROXY    = "hellfirepvp.modularmachinery.common.CommonProxy";
    public static final SimpleNetworkWrapper NET_CHANNEL     = MMCEUNetwork.CHANNEL;
    public static final TaskExecutor         EXECUTE_MANAGER = new TaskExecutor();
    public static final EventBus             EVENT_BUS       = new EventBus();

    @Mod.Instance(MODID)
    public static  ModularMachinery instance;
    public static  Logger           log;
    @SidedProxy(clientSide = CLIENT_PROXY, serverSide = COMMON_PROXY)
    public static  CommonProxy      proxy;
    private static boolean          devEnvCache = false;

    static {
        FluidRegistry.enableUniversalBucket();
    }

    private ReloadCoordinator reload;
    private CommandReload reloadCommand;

    public ModularMachinery() {
        MinecraftForge.EVENT_BUS.register(RegistrationEvent.class);
    }

    public static boolean isRunningInDevEnvironment() {
        return devEnvCache;
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        event.getModMetadata().version = VERSION;
        log = event.getModLog();
        devEnvCache = (Boolean) Launch.blackboard.get("fml.deobfuscatedEnvironment");

        MMCEUNetwork.register(Mods.AE2.isPresent(), Mods.ASTRAL_SORCERY.isPresent());

        BuiltinResources.registerAll(ResourceTypeRegistry.GLOBAL);
        BuiltinHatches.registerAll(HatchRegistry.GLOBAL);
        CompatPluginManager plugins = new CompatPluginManager().registerDefaults();
        plugins.load(ResourceTypeRegistry.GLOBAL, HatchRegistry.GLOBAL);
        plugins.failures().forEach((id, cause) -> log.error("Failed to load compatibility plugin " + id, cause));

        CommonProxy.loadModData(event.getModConfigurationDirectory());
        AdapterRegistry adapters = new AdapterRegistry();
        new BuiltinAdapterPlugin().register(adapters, ResourceTypeRegistry.GLOBAL);
        boolean craftTweaker = Mods.CRAFTTWEAKER.isPresent();
        reload = ReloadCoordinator.forDirectories(ResourceTypeRegistry.GLOBAL, adapters,
                () -> CommonProxy.dataHolder.getMachineryInputDirectory().toPath(),
                () -> CommonProxy.dataHolder.getRecipeDirectory().toPath(),
                craftTweaker ? CraftTweakerIRBridge.GLOBAL::snapshot : () -> new DefinitionIRBundle.Builder().build());
        reloadCommand = craftTweaker ? ModIntegrationCrafttweaker.install(reload) : new CommandReload(sender -> reload.reload());
        proxy.preInit();
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        proxy.init();
    }

    @Mod.EventHandler
    public void postInit(FMLPostInitializationEvent event) {
        proxy.postInit();
    }

    @Mod.EventHandler
    public void loadComplete(FMLLoadCompleteEvent event) {
        proxy.loadComplete();
    }

    @Mod.EventHandler
    public void onServerStart(FMLServerStartingEvent event) {
        //Cmd registration
        event.registerServerCommand(new CommandSyntax());
        event.registerServerCommand(new CommandHand());
        event.registerServerCommand(new CommandGetBluePrint());
        event.registerServerCommand(new CommandPerformanceReport());

        event.registerServerCommand(reloadCommand);
        CommandReload.report(null, reload.reload());
    }

}
