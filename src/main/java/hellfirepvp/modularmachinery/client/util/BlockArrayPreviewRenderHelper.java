/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.client.util;

import com.shiver.mmceu.client.preview.world.WorldPreviewManager;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import net.minecraft.client.Minecraft;

import javax.annotation.Nonnull;

/**
 * Thin compatibility facade delegating all in-world structure preview operations
 * to the sectioned VBO {@link WorldPreviewManager} pipeline.
 */
public class BlockArrayPreviewRenderHelper {

    /**
     * Zero-copy entry point used by JEI / Blueprint preview controllers.
     */
    public boolean startPreview(@Nonnull DynamicMachine machine, int dynamicPatternSize, long tickSnap) {
        return WorldPreviewManager.INSTANCE.startPreview(machine, dynamicPatternSize, tickSnap);
    }

    public boolean placePreview() {
        return WorldPreviewManager.INSTANCE.confirmPlacement();
    }

    public void tick() {
        WorldPreviewManager.INSTANCE.onClientTick();
    }

    void renderTranslucentBlocks() {
        renderTranslucentBlocks(Minecraft.getMinecraft().getRenderPartialTicks());
    }

    void renderTranslucentBlocks(float partialTicks) {
        WorldPreviewManager.INSTANCE.renderWorld(partialTicks);
    }

    public void unloadWorld() {
        WorldPreviewManager.INSTANCE.onWorldUnload();
    }

    public int getDynamicPatternSize() {
        return WorldPreviewManager.INSTANCE.getActiveDynamicPatternSize();
    }
}
