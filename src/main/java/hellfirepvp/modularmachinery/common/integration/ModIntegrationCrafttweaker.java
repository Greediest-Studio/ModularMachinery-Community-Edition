package hellfirepvp.modularmachinery.common.integration;

import com.shiver.mmceu.compat.crafttweaker.CraftTweakerIRBridge;
import com.shiver.mmceu.compat.crafttweaker.ZenUtilsReloadBridge;
import com.shiver.mmceu.compat.crafttweaker.builder.MagicResource;
import com.shiver.mmceu.core.command.CommandReload;
import com.shiver.mmceu.core.registry.ReloadCoordinator;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import crafttweaker.mc1120.events.ScriptRunEvent;
import hellfirepvp.modularmachinery.common.crafting.RecipeRegistry;
import hellfirepvp.modularmachinery.common.integration.crafttweaker.MachineBuilder;
import net.minecraft.command.ICommandSender;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

public class ModIntegrationCrafttweaker {
    private static ZenUtilsReloadBridge reload;

    public static CommandReload install(ReloadCoordinator coordinator) {
        ResourceTypeRegistry.GLOBAL.register(MagicResource.INSTANCE);
        reload = new ZenUtilsReloadBridge(CraftTweakerIRBridge.GLOBAL, coordinator);
        reload.install();
        return new CommandReload(reload::reload);
    }

    public static void reloadFromMMCommand(ICommandSender sender) {
        CommandReload.report(sender, reload.reload(sender));
    }

    @SubscribeEvent
    public void onScriptsLoading(ScriptRunEvent.Pre event) {
        if (CraftTweakerIRBridge.GLOBAL.reloading()) return;
        RecipeRegistry.getRegistry().clearLingeringRecipes();
        MachineBuilder.WAIT_FOR_LOAD.clear();
    }

    @SubscribeEvent
    public void onScriptsLoaded(ScriptRunEvent.Post event) {
        if (!CraftTweakerIRBridge.GLOBAL.reloading()) RecipeRegistry.reloadAdapters();
    }
}
