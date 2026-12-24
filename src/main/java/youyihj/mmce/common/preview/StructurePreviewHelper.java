package youyihj.mmce.common.preview;

import github.kasuminova.mmce.client.preview.world.WorldPreviewManager;
import hellfirepvp.modularmachinery.common.machine.DynamicMachine;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Client-side bridge invoked by {@link youyihj.mmce.common.item.MachineProjector}.
 */
public class StructurePreviewHelper {

    @SideOnly(Side.CLIENT)
    public static void renderMachinePreview(DynamicMachine machine, BlockPos pos) {
        World world = Minecraft.getMinecraft().world;
        if (world == null || machine == null || pos == null) {
            return;
        }
        IBlockState state = world.getBlockState(pos);
        EnumFacing facing = WorldPreviewManager.resolveControllerFacing(world, pos, state);
        WorldPreviewManager.INSTANCE.projectOrSnapToController(machine, pos, facing);
    }

    /**
     * Handles {@link youyihj.mmce.common.item.MachineProjector} right-click in air:
     * normal right-click toggles lock, sneak right-click clears the active world preview.
     *
     * @return {@code true} if an active world preview handled the gesture.
     */
    @SideOnly(Side.CLIENT)
    public static boolean handleProjectorAirRightClick(boolean sneaking) {
        WorldPreviewManager mgr = WorldPreviewManager.INSTANCE;
        if (!mgr.hasActivePreview()) {
            return false;
        }
        if (sneaking) {
            if (mgr.isPlacing()) {
                mgr.cancelPlacing();
            } else {
                mgr.clearWithFeedback();
            }
        } else if (mgr.isPlaced()) {
            mgr.toggleLock();
        }
        return true;
    }

    @SideOnly(Side.CLIENT)
    public static void reset() {
        WorldPreviewManager.INSTANCE.clear();
    }
}
