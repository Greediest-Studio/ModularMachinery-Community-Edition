package com.shiver.mmceu.core.network;

import com.shiver.mmceu.MMCEUConstants;
import com.shiver.mmceu.MMCEUMod;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;

public final class MMCEUNetwork {
    public static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel(MMCEUConstants.MODID);
    private static PacketRegistry registry;

    private MMCEUNetwork() {}

    public static synchronized void register(boolean ae2, boolean astralSorcery) {
        if (registry != null) {
            throw new IllegalStateException("MMCEU packets already registered");
        }
        PacketRegistry plan = PacketRegistry.plan(ae2, astralSorcery);
        plan.bind(CHANNEL::registerMessage);
        registry = plan;
        MMCEUMod.LOG.info(
                "MMCEU network protocol {} ({} handlers, AE2={}, Astral Sorcery={})",
                plan.getProtocolHash(),
                plan.entries().size(),
                ae2,
                astralSorcery);
    }

    public static synchronized String getProtocolHash() {
        if (registry == null) {
            throw new IllegalStateException("MMCEU packets have not been registered");
        }
        return registry.getProtocolHash();
    }
}
