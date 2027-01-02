package com.shiver.mmceu.compat.magic.naturesaura;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.resource.TransactionLog;
import de.ellpeck.naturesaura.api.aura.chunk.IAuraChunk;
import java.lang.reflect.Proxy;
import java.util.List;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class AuraWorldTransferTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    private static final class FullHatch implements AuraResourceType.Handler {
        final int[] spots = {10, 100};
        int limit = Integer.MAX_VALUE;
        final IAuraChunk chunk = (IAuraChunk) Proxy.newProxyInstance(
                IAuraChunk.class.getClassLoader(), new Class<?>[] {IAuraChunk.class}, (proxy, method, args) -> {
                    int index = ((BlockPos) args[0]).getX();
                    int amount = (int) args[1];
                    if (method.getName().equals("storeAura")) {
                        int stored = Math.min(amount, limit);
                        spots[index] += stored;
                        return stored;
                    }
                    if (method.getName().equals("drainAura")) {
                        spots[index] -= amount;
                        return amount;
                    }
                    throw new AssertionError(method);
                });

        public int storedAura() {
            return 10;
        }

        public int maxAura() {
            return 10;
        }

        public int drainBuffered(int amount, boolean simulate) {
            return 0;
        }

        public int storeBuffered(int amount, boolean simulate) {
            return 0;
        }

        public boolean canForceDrain() {
            return false;
        }

        public void forceDrainWorld(int amount) {
            spots[1] -= amount;
        }

        public void forceRestoreWorld(int amount) {
            spots[0] += amount;
        }

        public Runnable storeWorldWithUndo(int amount) {
            BlockPos.MutableBlockPos spot = new BlockPos.MutableBlockPos(0, 0, 0);
            Runnable undo = NaturesAuraPlugin.AuraHatchBehavior.storeAt(chunk, spot, amount);
            spot.setPos(1, 0, 0);
            return undo;
        }

        public void setChangeListener(Runnable cb) {}

        public long amount() {
            return storedAura();
        }

        public long capacity() {
            return maxAura();
        }

        public String unit() {
            return "aura";
        }
    }

    @Test
    public void laterFailureRestoresTheOriginalSpot() {
        FullHatch hatch = new FullHatch();
        AuraResourceType type = AuraResourceType.INSTANCE;
        TransactionLog tx = new TransactionLog();
        assertTrue(type.reserveOutput(type.cost(10, true), 1, List.of(hatch), tx));
        tx.record(new TransactionLog.Action() {
            public void commit() {
                assertArrayEquals(new int[] {20, 100}, hatch.spots);
                throw new TransactionLog.TransferRejected("Later output failed");
            }

            public void rollback() {}
        });
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertArrayEquals(new int[] {10, 100}, hatch.spots);
    }

    @Test
    public void incompleteWorldStoreReversesOnlyTheAcceptedAmount() {
        FullHatch hatch = new FullHatch();
        hatch.limit = 4;
        AuraResourceType type = AuraResourceType.INSTANCE;
        TransactionLog tx = new TransactionLog();
        assertTrue(type.reserveOutput(type.cost(10, true), 1, List.of(hatch), tx));
        assertThrows(TransactionLog.TransferRejected.class, tx::commit);
        assertArrayEquals(new int[] {10, 100}, hatch.spots);
    }
}
