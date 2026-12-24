package github.kasuminova.mmce.mixin.minecraft;

import github.kasuminova.mmce.client.preview.world.WorldPreviewManager;
import github.kasuminova.mmce.client.renderer.ControllerModelRenderManager;
import hellfirepvp.modularmachinery.common.base.Mods;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.client.MinecraftForgeClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@SuppressWarnings("MethodMayBeStatic")
@Mixin(RenderGlobal.class)
public class MixinRenderGlobal {

    @Inject(method = "renderEntities",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/tileentity/TileEntityRendererDispatcher;drawBatch(I)V",
            shift = At.Shift.AFTER,
            remap = false
        )
    )
    private void hookTESRComplete(final Entity renderViewEntity, final ICamera camera, final float partialTicks, final CallbackInfo ci) {
        // Use RenderPass 0, prevent twice render.
        if (Mods.GECKOLIB.isPresent() && MinecraftForgeClient.getRenderPass() == 0) {
            ControllerModelRenderManager.INSTANCE.draw();
            ControllerModelRenderManager.INSTANCE.checkControllerState();
        }
    }

    @Inject(method = "notifyBlockUpdate", at = @At("TAIL"))
    private void hookNotifyBlockUpdate(World worldIn, BlockPos pos, IBlockState oldState, IBlockState newState, int flags, CallbackInfo ci) {
        if (pos != null) {
            WorldPreviewManager.INSTANCE.onWorldBlockChanged(pos.getX(), pos.getY(), pos.getZ());
        }
    }

    @Inject(method = "markBlockRangeForRenderUpdate", at = @At("TAIL"))
    private void hookMarkBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2, CallbackInfo ci) {
        WorldPreviewManager.INSTANCE.onWorldBlockRangeChanged(x1, y1, z1, x2, y2, z2);
    }

}
