package com.shiver.mmceu.client.preview;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;

@Mod.EventBusSubscriber(modid = "mmceu", value = Side.CLIENT)
public final class ClientClock {
    private static long tick;

    private ClientClock() {}

    public static long ticks() {
        return tick;
    }

    @SubscribeEvent
    public static void advance(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            tick++;
        }
    }
}
