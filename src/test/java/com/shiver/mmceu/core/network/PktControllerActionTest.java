package com.shiver.mmceu.core.network;

import static org.junit.Assert.*;

import com.shiver.mmceu.machine.TileController;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.init.Bootstrap;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class PktControllerActionTest {
    @BeforeClass
    public static void setup() {
        Bootstrap.register();
    }

    @Test
    public void thresholdSelectionRoundTripsBeforeFormationAndSyncsToViewers() {
        TileController server = new TileController();
        TileController viewer = new TileController();
        server.setPos(new BlockPos(9, 50, -12));
        assertEquals(1, server.shutdownThreshold());
        assertEquals(1, server.getUpdateTag().getInteger("ShutdownThreshold"));
        ByteBuf buf = Unpooled.buffer();
        try {
            for (int level = 15; level >= 0; level--) {
                int action = PktControllerAction.redstoneAction(level);
                assertTrue(action < 0
                        && action != PktControllerAction.REFRESH
                        && action != PktControllerAction.TOGGLE_MODEL);
                new PktControllerAction(server.getPos(), action).toBytes(buf.clear());
                PktControllerAction received = new PktControllerAction();
                received.fromBytes(buf);
                assertEquals(server.getPos(), received.pos);
                received.apply(null, server);
                assertEquals(level, server.shutdownThreshold());
                viewer.handleUpdateTag(server.getUpdateTag());
                assertEquals(level, viewer.shutdownThreshold());
                TileController restored = new TileController();
                restored.readFromNBT(server.writeToNBT(new NBTTagCompound()));
                assertEquals(level, restored.shutdownThreshold());
            }
        } finally {
            buf.release();
        }
    }

    @Test
    public void invalidActionsCannotChangeThreshold() {
        TileController tile = new TileController();
        tile.setShutdownThreshold(9);
        for (int action :
                new int[] {PktControllerAction.redstoneAction(15) - 1, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            new PktControllerAction(tile.getPos(), action).apply(null, tile);
            assertEquals(9, tile.shutdownThreshold());
        }
        for (int level : new int[] {-1, 16}) {
            assertThrows(IllegalArgumentException.class, () -> PktControllerAction.redstoneAction(level));
            tile.setShutdownThreshold(level);
            assertEquals(9, tile.shutdownThreshold());
        }
    }

    @Test
    public void changedThresholdSurvivesPendingMachineData() {
        NBTTagCompound saved = new NBTTagCompound();
        saved.setString("Machine", "mmceu:unknown_redstone_test_machine");
        saved.setInteger("ShutdownThreshold", 2);
        TileController tile = new TileController();
        tile.readFromNBT(saved);
        assertTrue(tile.hasPendingNbt());
        tile.setShutdownThreshold(12);
        NBTTagCompound result = tile.writeToNBT(new NBTTagCompound());
        assertEquals(12, result.getInteger("ShutdownThreshold"));
        assertEquals(saved.getString("Machine"), result.getString("Machine"));
    }
}
