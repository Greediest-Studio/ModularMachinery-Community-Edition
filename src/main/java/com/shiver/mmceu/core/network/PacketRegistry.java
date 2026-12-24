package com.shiver.mmceu.core.network;

import github.kasuminova.mmce.common.network.PktAutoAssemblyRequest;
import github.kasuminova.mmce.common.network.PktMEInputBusInvAction;
import github.kasuminova.mmce.common.network.PktMEInputBusRecipeTransfer;
import github.kasuminova.mmce.common.network.PktMEOutputBusStackSizeChange;
import github.kasuminova.mmce.common.network.PktMEPatternProviderAction;
import github.kasuminova.mmce.common.network.PktMEPatternProviderHandlerItems;
import github.kasuminova.mmce.common.network.PktPerformanceReport;
import github.kasuminova.mmce.common.network.PktSwitchGuiMEOutputBus;
import hellfirepvp.modularmachinery.common.network.PktAssemblyReport;
import hellfirepvp.modularmachinery.common.network.PktControllerGeoModelToggle;
import hellfirepvp.modularmachinery.common.network.PktControllerModeSelect;
import hellfirepvp.modularmachinery.common.network.PktControllerStructureRefresh;
import hellfirepvp.modularmachinery.common.network.PktCopyToClipboard;
import hellfirepvp.modularmachinery.common.network.PktGroupInputConfig;
import hellfirepvp.modularmachinery.common.network.PktInteractFluidTankGui;
import hellfirepvp.modularmachinery.common.network.PktParallelControllerUpdate;
import hellfirepvp.modularmachinery.common.network.PktSmartInterfaceUpdate;
import hellfirepvp.modularmachinery.common.network.PktSyncSelection;
import kport.modularmagic.common.network.StarlightMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.relauncher.Side;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import static net.minecraftforge.fml.relauncher.Side.CLIENT;
import static net.minecraftforge.fml.relauncher.Side.SERVER;

/** Immutable wire plan. Constructing a plan never initializes a channel or instantiates a handler. */
public final class PacketRegistry {
    private final List<Entry<?>> entries;
    private final String protocolHash;

    private PacketRegistry(List<Entry<?>> entries) {
        this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
        this.protocolHash = fingerprint(this.entries);
    }

    public static PacketRegistry plan(boolean ae2, boolean astralSorcery) {
        Builder plan = new Builder();
        plan.add(CLIENT, PktCopyToClipboard.class);
        plan.add(CLIENT, PktSyncSelection.class);
        plan.add(CLIENT, PktPerformanceReport.class);
        plan.add(CLIENT, PktAssemblyReport.class);

        plan.add(SERVER, PktGroupInputConfig.class);
        plan.add(SERVER, PktInteractFluidTankGui.class);
        plan.add(SERVER, PktSmartInterfaceUpdate.class);
        plan.add(SERVER, PktParallelControllerUpdate.class);
        plan.add(SERVER, PktControllerModeSelect.class);
        plan.add(SERVER, PktControllerStructureRefresh.class);
        plan.add(SERVER, PktControllerGeoModelToggle.class);
        plan.add(SERVER, PktAutoAssemblyRequest.class);

        // Reserve disabled slots without resolving optional packet classes.
        plan.optional(ae2, CLIENT, () -> PktMEPatternProviderHandlerItems.class);
        plan.optional(ae2, SERVER, () -> PktMEInputBusInvAction.class);
        plan.optional(ae2, SERVER, () -> PktMEInputBusRecipeTransfer.class);
        plan.optional(ae2, SERVER, () -> PktMEPatternProviderAction.class);
        plan.optional(ae2, SERVER, () -> PktMEOutputBusStackSizeChange.class);
        plan.optional(ae2, SERVER, () -> PktSwitchGuiMEOutputBus.class);

        // Forge shares one class -> byte encoder across both channels.
        plan.optionalBidirectional(astralSorcery, () -> StarlightMessage.class, () -> StarlightMessage.StarlightMessageHandler.class);
        plan.add(CLIENT, PktStructureDiagnostic.class);
        return new PacketRegistry(plan.entries);
    }

    public List<Entry<?>> entries() {
        return entries;
    }

    public String getProtocolHash() {
        return protocolHash;
    }

    public void bind(Registrar registrar) {
        for (Entry<?> entry : entries) {
            entry.bind(registrar);
        }
    }

    @FunctionalInterface
    public interface Registrar {
        <M extends IMessage> void register(Class<? extends IMessageHandler<M, IMessage>> handler,
                                           Class<M> message, int discriminator, Side side);
    }

    public static final class Entry<M extends IMessage> {
        public final int discriminator;
        public final Side side;
        public final Class<M> message;
        public final Class<? extends IMessageHandler<M, IMessage>> handler;

        private Entry(int id, Side side, Class<M> message, Class<? extends IMessageHandler<M, IMessage>> handler) {
            this.discriminator = id;
            this.side = side;
            this.message = message;
            this.handler = handler;
        }

        private void bind(Registrar registrar) {
            registrar.register(handler, message, discriminator, side);
        }

        @Override
        public String toString() {
            return discriminator + "|" + side.name() + "|" + message.getName();
        }
    }

    static final class Builder {
        private final List<Entry<?>> entries = new ArrayList<>();
        private int nextId;

        <M extends IMessage & IMessageHandler<M, IMessage>> void add(Side side, Class<M> message) {
            register(nextId, side, message, message);
            nextId++;
        }

        <M extends IMessage & IMessageHandler<M, IMessage>> void optional(boolean enabled, Side side,
                                                                           Supplier<Class<M>> message) {
            if (enabled) {
                add(side, message.get());
            } else {
                nextId++;
            }
        }

        <M extends IMessage> void optionalBidirectional(boolean enabled, Supplier<Class<M>> message,
                Supplier<Class<? extends IMessageHandler<M, IMessage>>> handler) {
            if (enabled) {
                Class<M> type = message.get();
                Class<? extends IMessageHandler<M, IMessage>> receiver = handler.get();
                register(nextId, CLIENT, type, receiver);
                register(nextId, SERVER, type, receiver);
            }
            nextId++;
        }

        <M extends IMessage> void register(int id, Side side, Class<M> message,
                                            Class<? extends IMessageHandler<M, IMessage>> handler) {
            if (id < 0 || id > 255) {
                throw new IllegalStateException("Discriminator exceeds Forge's byte range: " + id);
            }
            for (Entry<?> prior : entries) {
                if (prior.discriminator == id && (prior.side == side || prior.message != message)) {
                    throw new IllegalStateException("Discriminator " + id + " already assigned to " + prior);
                }
                if (prior.message == message && (prior.side == side || prior.discriminator != id)) {
                    throw new IllegalStateException("Message already assigned to " + prior);
                }
            }
            entries.add(new Entry<>(id, side, message, handler));
        }
    }

    private static String fingerprint(List<Entry<?>> entries) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (Entry<?> entry : entries) {
                digest.update((entry + "\n").getBytes(StandardCharsets.UTF_8));
            }
            byte[] bytes = digest.digest();
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(Character.forDigit((bytes[i] >>> 4) & 15, 16));
                hex.append(Character.forDigit(bytes[i] & 15, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
