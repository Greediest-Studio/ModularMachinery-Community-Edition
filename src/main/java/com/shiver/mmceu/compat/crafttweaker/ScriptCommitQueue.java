package com.shiver.mmceu.compat.crafttweaker;

import com.shiver.mmceu.MMCEUConstants;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/** The Forge subscriber must also be loadable on installations without the scripting mod. */
@Mod.EventBusSubscriber(modid = MMCEUConstants.MODID)
public final class ScriptCommitQueue {
    private ScriptCommitQueue() {}

    @SubscribeEvent public static void serverTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && Loader.isModLoaded("crafttweaker"))
            CraftTweakerIRBridge.GLOBAL.drainSyncTasks();
    }
}
