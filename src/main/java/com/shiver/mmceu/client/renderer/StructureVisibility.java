package com.shiver.mmceu.client.renderer;

import com.shiver.mmceu.client.preview.data.PreviewPattern;
import com.shiver.mmceu.client.renderer.geo.GeckoClientBridge;
import com.shiver.mmceu.client.renderer.geo.GeckoSupport;
import com.shiver.mmceu.machine.TileController;
import com.shiver.mmceu.structure.compiled.CompiledStructure;
import com.shiver.mmceu.structure.spec.MachineDefinition;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.util.math.BlockPos;

public final class StructureVisibility {
    private StructureVisibility() {}

    public static boolean visible(TileController tile) {
        return !tile.isInvalid()
                && tile.modelEnabled()
                && tile.structure() != null
                && tile.structure().structureState() == com.shiver.mmceu.api.structure.StructureState.FORMED
                && GeckoSupport.available()
                && GeckoClientBridge.hasModel(tile);
    }

    public static void update(TileController tile) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!mc.isCallingFromMinecraftThread()) {
            mc.addScheduledTask(() -> update(tile));
            return;
        }
        if (mc.world == null || tile.getWorld() != mc.world) {
            return;
        }
        MachineDefinition machine = tile.structure().definition;
        CompiledStructure pattern = tile.structure().compiledStructure();
        BlockPos origin = tile.getPos();
        LongSet dirty;
        if (!visible(tile)) {
            dirty = BlockModelHider.CLIENT.remove(origin.toLong());
        } else {
            List<BlockPos> positions = new ArrayList<>();
            positions.add(origin);
            if (machine.visual.hideStructure) {
                new PreviewPattern(
                                pattern,
                                tile.structure().activeDynamicRepeats(),
                                tile.structure().activeDynamicDirections())
                        .visit((x, y, z, palette) -> positions.add(origin.add(x, y, z)), () -> false);
            }
            dirty = BlockModelHider.CLIENT.hide(origin.toLong(), positions);
        }
        redraw(mc, dirty);
    }

    public static void remove(TileController tile) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world != null && tile.getWorld() == mc.world) {
            redraw(mc, BlockModelHider.CLIENT.remove(tile.getPos().toLong()));
        }
    }

    private static void redraw(Minecraft mc, LongSet dirty) {
        for (long key : dirty) {
            int x = BlockModelHider.originX(key), y = BlockModelHider.originY(key), z = BlockModelHider.originZ(key);
            mc.renderGlobal.markBlockRangeForRenderUpdate(x + 1, y + 1, z + 1, x + 14, y + 14, z + 14);
        }
    }
}
