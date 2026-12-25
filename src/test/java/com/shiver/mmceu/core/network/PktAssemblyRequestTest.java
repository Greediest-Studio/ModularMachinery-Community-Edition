package com.shiver.mmceu.core.network;

import static org.junit.Assert.*;

import com.shiver.mmceu.api.structure.BlockMatcher;
import com.shiver.mmceu.core.item.ItemConstructTool;
import com.shiver.mmceu.machine.ControllerFixture;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.spec.DynamicPatternSpec;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import com.shiver.mmceu.structure.spec.StructureBlueprint;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import net.minecraft.init.Blocks;
import net.minecraft.init.Bootstrap;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import org.junit.BeforeClass;
import org.junit.Test;

public class PktAssemblyRequestTest {
    @BeforeClass
    public static void bootstrap() {
        Bootstrap.register();
    }

    @Test
    public void optionalLengthPreservesLegacyPacketsHandAndAction() {
        ByteBuf bytes = Unpooled.buffer();
        try {
            BlockPos pos = new BlockPos(-11, 45, 67);
            PktAssemblyRequest decoded = new PktAssemblyRequest();
            new PktAssemblyRequest(pos, EnumHand.OFF_HAND, true, 9999).toBytes(bytes);
            decoded.fromBytes(bytes);
            assertEquals(9999, decoded.requestedDynamicSize());
            assertEquals(pos, decoded.pos);
            assertEquals(3, decoded.action);
            assertFalse(bytes.isReadable());
            PacketBufUtil.writeBlockPos(bytes, pos);
            bytes.writeInt(0);
            decoded.fromBytes(bytes);
            assertEquals(-1, decoded.requestedDynamicSize());
            assertEquals(0, decoded.action);
            assertEquals(-1, new PktAssemblyRequest(pos, EnumHand.MAIN_HAND, false).requestedDynamicSize());
        } finally {
            bytes.release();
        }
    }

    private static PktAssemblyRequest request(boolean dismantle, int size) {
        return new PktAssemblyRequest(BlockPos.ORIGIN, EnumHand.MAIN_HAND, dismantle, size);
    }

    @Test
    public void serverClampsEachPatternAndIgnoresProjectedLengthsForFormedOrDismantle() {
        try (ControllerFixture f = new ControllerFixture(1, 1, 0)) {
            BlockMatcher stone = BlockMatcher.wildcard(Blocks.STONE);
            StructureBlueprint blueprint = StructureBlueprint.builder()
                    .dynamic(DynamicPatternSpec.builder("arm")
                            .start(2, 0, 0)
                            .face(EnumFacing.NORTH)
                            .face(EnumFacing.SOUTH)
                            .repeats(1, 5)
                            .place(0, 0, 0, stone)
                            .build())
                    .dynamic(DynamicPatternSpec.builder("tube")
                            .start(4, 0, 0)
                            .step(0, 1, 0)
                            .repeats(3, 4)
                            .place(0, 0, 0, stone)
                            .build())
                    .build();
            MachineDefinition machine =
                    new MachineDefinition(f.definition.meta, blueprint, f.definition.behavior, f.definition.visual);
            TileController tile =
                    new TileController(machine, EnumFacing.NORTH, f.types, new ControllerFixture.Driver());
            tile.attach(f.scheduler, f.index, f);
            assertEquals(4, request(false, -5).plan(tile.structure()).size());
            assertEquals(4, request(false, -1).plan(tile.structure()).size());
            assertEquals(5, request(false, 2).plan(tile.structure()).size());
            assertEquals(9, request(false, 9999).plan(tile.structure()).size());
            assertEquals(4, request(true, 9999).plan(tile.structure()).size());
            tile.structure().onStructureFormed(new int[] {3, 4}, new int[] {1, 0});
            assertEquals(7, request(false, 9999).plan(tile.structure()).size());
            assertEquals(7, request(true, 1).plan(tile.structure()).size());
            tile.detach();
        }
    }

    @Test
    public void commonToolAndPacketClassesHaveNoClientReferences() throws Exception {
        for (Class<?> type : new Class<?>[] {ItemConstructTool.class, PktAssemblyRequest.class}) {
            String path = type.getName().replace('.', '/') + ".class";
            String bytecode = new String(
                    Files.readAllBytes(Paths.get("build/classes/java/main", path)), StandardCharsets.ISO_8859_1);
            assertFalse(path, bytecode.contains("net/minecraft/client/"));
            assertFalse(path, bytecode.contains("com/shiver/mmceu/client/"));
        }
    }
}
