package com.shiver.mmceu.core.network;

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
        plan.add(CLIENT, PktPerformanceReport.class);
        plan.add(CLIENT, PktAssemblyReport.class);
        plan.add(SERVER, PktAssemblyRequest.class);
        plan.add(SERVER, PktControllerAction.class);
        plan.add(CLIENT, PktStructureDiagnostic.class);
        plan.add(CLIENT, com.shiver.mmceu.client.gui.PanelSnapshot.class);
        plan.add(SERVER, com.shiver.mmceu.client.gui.HatchAction.class);
        plan.optional(ae2, SERVER, () -> com.shiver.mmceu.compat.ae2.PktPatternAction.class);
        plan.optional(astralSorcery, CLIENT, () -> com.shiver.mmceu.compat.magic.PktStarlight.class);
        plan.add(CLIENT, PktSyncSelection.class);
        plan.optional(ae2, SERVER, () -> com.shiver.mmceu.compat.ae2.PktMEStackSize.class);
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
