package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.core.command.CommandReload;
import com.shiver.mmceu.core.registry.ReloadCoordinator;
import com.shiver.mmceu.recipe.loader.LoadReport;
import net.minecraft.command.ICommandSender;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import youyihj.zenutils.ZenUtils;
import youyihj.zenutils.api.reload.ScriptReloadEvent;
import youyihj.zenutils.impl.reload.ReloadCommand;

/** The optional event subscriber is linked only after the mod presence check. */
public final class ZenUtilsReloadBridge {
    private final CraftTweakerIRBridge scripts;
    private final ReloadCoordinator coordinator;
    private Events events;

    public ZenUtilsReloadBridge(CraftTweakerIRBridge scripts, ReloadCoordinator coordinator) {
        this.scripts = scripts;
        this.coordinator = coordinator;
    }

    public void install() {
        if (events == null && Loader.isModLoaded("zenutils")) {
            events = new Events(this);
            MinecraftForge.EVENT_BUS.register(events);
        }
    }

    public LoadReport reload(ICommandSender sender) {
        return events == null ? coordinator.reload() : events.run(sender);
    }

    public void beforeScripts() {
        scripts.beginReload();
        scripts.clearForReload();
    }

    public LoadReport afterScripts(boolean success) {
        if (!scripts.reloading()) return ReloadCoordinator.failure("Missing script reload pre-event");
        try {
            if (!success) return ReloadCoordinator.failure("ZenUtils reported script errors, see crafttweaker.log");
            return coordinator.reload(scripts::publishReload);
        } finally {
            scripts.abortReload();
        }
    }

    public static final class Events {
        private final ZenUtilsReloadBridge bridge;
        private boolean commanded;
        private boolean completed;
        private boolean successful;

        Events(ZenUtilsReloadBridge bridge) { this.bridge = bridge; }

        LoadReport run(ICommandSender sender) {
            if (commanded || bridge.scripts.reloading()) return ReloadCoordinator.failure("Script reload in progress");
            commanded = true;
            completed = false;
            try {
                ReloadCommand.reloadScripts(sender);
                if (!completed) return ReloadCoordinator.failure("ZenUtils reload did not complete");
                return bridge.afterScripts(successful);
            } catch (RuntimeException | LinkageError e) {
                return ReloadCoordinator.failure(e.toString());
            } finally {
                bridge.scripts.abortReload();
                commanded = false;
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void pre(ScriptReloadEvent.Pre event) {
            bridge.beforeScripts();
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void post(ScriptReloadEvent.Post event) {
            // Post also fires on a script error. For /mm-reload wait for all subscribers to return.
            successful = !ZenUtils.crafttweakerLogger.hasError();
            completed = true;
            if (!commanded) CommandReload.report(event.getRequester(), bridge.afterScripts(successful));
        }
    }
}
