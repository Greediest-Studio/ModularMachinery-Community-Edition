package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.core.command.CommandReload;
import com.shiver.mmceu.core.registry.ReloadCoordinator;
import com.shiver.mmceu.recipe.loader.LoadReport;
import net.minecraft.command.ICommandSender;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.eventhandler.Event;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;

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
            try {
                events = new Events(this);
                MinecraftForge.EVENT_BUS.register(events);
            } catch (ReflectiveOperationException | LinkageError error) {
                com.shiver.mmceu.MMCEUMod.LOG.error("Cannot attach ZenUtils script reload listener", error);
            }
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
        if (!scripts.reloading()) {
            return ReloadCoordinator.failure("Missing script reload pre-event");
        }
        try {
            if (!success) {
                return ReloadCoordinator.failure("ZenUtils reported script errors, see crafttweaker.log");
            }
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

        private final Class<?> preEvent, postEvent;
        private final java.lang.reflect.Method reload, requester, hasError;
        private final java.lang.reflect.Field logger;

        Events(ZenUtilsReloadBridge bridge) throws ReflectiveOperationException {
            this.bridge = bridge;
            Class<?> mod = Loader.instance()
                    .getIndexedModList()
                    .get("zenutils")
                    .getMod()
                    .getClass();
            String root = mod.getPackage().getName();
            ClassLoader loader = mod.getClassLoader();
            preEvent = loader.loadClass(root + ".api.reload.ScriptReloadEvent$Pre");
            postEvent = loader.loadClass(root + ".api.reload.ScriptReloadEvent$Post");
            requester = postEvent.getMethod("getRequester");
            reload = loader.loadClass(root + ".impl.reload.ReloadCommand")
                    .getMethod("reloadScripts", ICommandSender.class);
            logger = mod.getField("crafttweakerLogger");
            hasError = logger.getType().getMethod("hasError");
        }

        LoadReport run(ICommandSender sender) {
            if (commanded || bridge.scripts.reloading()) {
                return ReloadCoordinator.failure("Script reload in progress");
            }
            commanded = true;
            completed = false;
            try {
                reload.invoke(null, sender);
                if (!completed) {
                    return ReloadCoordinator.failure("ZenUtils reload did not complete");
                }
                return bridge.afterScripts(successful);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                return ReloadCoordinator.failure(e.toString());
            } finally {
                bridge.scripts.abortReload();
                commanded = false;
            }
        }

        @SubscribeEvent(priority = EventPriority.HIGHEST)
        public void pre(Event event) {
            if (preEvent.isInstance(event)) {
                bridge.beforeScripts();
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void post(Event event) {
            if (!postEvent.isInstance(event)) {
                return;
            }
            try {
                successful = !Boolean.TRUE.equals(hasError.invoke(logger.get(null)));
                completed = true;
                if (!commanded) {
                    CommandReload.report((ICommandSender) requester.invoke(event), bridge.afterScripts(successful));
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                bridge.scripts.abortReload();
                completed = false;
                com.shiver.mmceu.MMCEUMod.LOG.error("Cannot finish script reload", error);
            }
        }
    }
}
