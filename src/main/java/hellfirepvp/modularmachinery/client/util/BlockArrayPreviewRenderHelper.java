/*******************************************************************************
 * HellFirePvP / Modular Machinery 2019
 *
 * This project is licensed under GNU GENERAL PUBLIC LICENSE Version 3.
 * The source code is available on github: https://github.com/HellFirePvP/ModularMachinery
 * For further details, see the License file there.
 ******************************************************************************/

package hellfirepvp.modularmachinery.client.util;

import github.kasuminova.mmce.client.preview.world.WorldPreviewManager;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import net.minecraft.client.Minecraft;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Thin compatibility facade delegating all in-world structure preview operations
 * to the sectioned VBO {@link WorldPreviewManager} pipeline.
 */
public class BlockArrayPreviewRenderHelper {

    @Nullable
    private DynamicMachineRenderContext legacyContext = null;

    /**
     * Zero-copy entry point used by JEI / Blueprint preview controllers.
     */
    public boolean startPreview(@Nonnull DynamicMachine machine, int dynamicPatternSize, long tickSnap) {
        this.legacyContext = null;
        return WorldPreviewManager.INSTANCE.startPreview(machine, dynamicPatternSize, tickSnap);
    }

    /**
     * Legacy compatibility entry point for external callers holding a {@link DynamicMachineRenderContext}.
     */
    public boolean startPreview(@Nullable DynamicMachineRenderContext currentContext) {
        if (currentContext == null || currentContext.getDisplayedMachine() == null || currentContext.getShiftSnap() == -1) {
            return false;
        }
        this.legacyContext = currentContext;
        return WorldPreviewManager.INSTANCE.startPreview(
            currentContext.getDisplayedMachine(),
            currentContext.getDynamicPatternSize(),
            currentContext.getShiftSnap()
        );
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
        this.legacyContext = null;
        WorldPreviewManager.INSTANCE.onWorldUnload();
    }

    @Nullable
    public DynamicMachineRenderContext getContext() {
        return WorldPreviewManager.INSTANCE.hasActivePreview() ? legacyContext : null;
    }

    public int getDynamicPatternSize() {
        if (WorldPreviewManager.INSTANCE.hasActivePreview()) {
            return WorldPreviewManager.INSTANCE.getActiveDynamicPatternSize();
        }
        return legacyContext != null ? legacyContext.getDynamicPatternSize() : 0;
    }
}
