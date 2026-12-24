package com.shiver.mmceu.core.network;

import github.kasuminova.mmce.common.network.PktMEInputBusRecipeTransfer;
import github.kasuminova.mmce.common.network.PktMEOutputBusStackSizeChange;
import hellfirepvp.modularmachinery.common.network.PktAssemblyReport;
import hellfirepvp.modularmachinery.common.network.PktCopyToClipboard;
import kport.modularmagic.common.network.StarlightMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.relauncher.Side;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static net.minecraftforge.fml.relauncher.Side.CLIENT;
import static net.minecraftforge.fml.relauncher.Side.SERVER;
import static org.junit.Assert.*;

public class PacketRegistryTest {
    // Wire compatibility pins. Changing the plan requires reviewing all four combinations.
    @Test
    public void optionalPacketsDoNotShiftOtherIds() {
        WireTable full = checkPlan(true, true, 21, "d4d92191cf98771d");
        WireTable core = checkPlan(false, false, 13, "b928c56da3900718");
        WireTable ae2 = checkPlan(true, false, 19, "05ef9a24f04193a6");
        WireTable astral = checkPlan(false, true, 15, "5cb80591e6a400d9");
        for (WireTable subset : new WireTable[]{core, ae2, astral}) {
            assertTrue(full.rows.containsAll(subset.rows));
            assertTrue(subset.rows.containsAll(core.rows));
        }
        assertEquals(20, full.encoders.size());
        assertEquals(Integer.valueOf(19), core.encoders.get(PktStructureDiagnostic.class));
        assertTrue(core.rows.contains("CLIENT/19/" + PktStructureDiagnostic.class.getName()));
        assertEquals(2, full.rows.size() - ae2.rows.size());
        assertFalse(ae2.encoders.containsKey(StarlightMessage.class));
        assertFalse(astral.encoders.containsKey(PktMEInputBusRecipeTransfer.class));
        assertNotEquals(ae2.encoders.get(PktMEInputBusRecipeTransfer.class),
                ae2.encoders.get(PktMEOutputBusStackSizeChange.class));
        assertEquals(Integer.valueOf(14), ae2.encoders.get(PktMEInputBusRecipeTransfer.class));
        assertEquals(Integer.valueOf(16), ae2.encoders.get(PktMEOutputBusStackSizeChange.class));
    }

    private static WireTable checkPlan(boolean ae2, boolean astral, int count, String hash) {
        PacketRegistry registry = PacketRegistry.plan(ae2, astral);
        assertEquals(hash, registry.getProtocolHash());
        assertEquals(hash, PacketRegistry.plan(ae2, astral).getProtocolHash());
        WireTable wire = new WireTable();
        registry.bind(wire);
        assertEquals(count, wire.rows.size());
        System.out.printf("AE2=%s AS=%s registrations=%d hash=%s%n", ae2, astral, count, hash);
        if (ae2 && astral) {
            registry.entries().forEach(System.out::println);
        }
        return wire;
    }

    // Model Forge's shared codec and side-specific handler tables without creating a channel.
    private static final class WireTable implements PacketRegistry.Registrar {
        final Set<String> rows = new HashSet<>();
        final Map<Class<?>, Integer> encoders = new HashMap<>();
        final Map<Integer, Class<?>> decoders = new HashMap<>();
        final Set<String> handlers = new HashSet<>();

        @Override
        public <M extends IMessage> void register(Class<? extends IMessageHandler<M, IMessage>> handler,
                                                  Class<M> message, int id, Side side) {
            assertTrue(handlers.add(side + "/" + id));
            assertTrue(rows.add(side + "/" + id + "/" + message.getName()));
            assertEquals(Integer.valueOf(id), encoders.computeIfAbsent(message, key -> id));
            assertSame(message, decoders.computeIfAbsent(id, key -> message));
            assertSame(message == StarlightMessage.class ? StarlightMessage.StarlightMessageHandler.class : message, handler);
        }
    }

    @Test
    public void rejectsDuplicatesAndWireAliasesBeforeBinding() {
        PacketRegistry.Builder plan = new PacketRegistry.Builder();
        plan.add(CLIENT, PktCopyToClipboard.class);
        assertThrows(IllegalStateException.class, () -> plan.add(CLIENT, PktCopyToClipboard.class));
        assertThrows(IllegalStateException.class, () ->
                plan.register(0, CLIENT, PktAssemblyReport.class, PktAssemblyReport.class));
        assertThrows(IllegalStateException.class, () ->
                plan.register(0, SERVER, PktAssemblyReport.class, PktAssemblyReport.class));
        assertThrows(IllegalStateException.class, () ->
                plan.register(1, SERVER, PktCopyToClipboard.class, PktCopyToClipboard.class));
        assertThrows(IllegalStateException.class, () ->
                plan.register(256, CLIENT, PktAssemblyReport.class, PktAssemblyReport.class));
    }
}
