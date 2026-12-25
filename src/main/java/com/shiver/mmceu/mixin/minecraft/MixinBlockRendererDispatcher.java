package com.shiver.mmceu.mixin.minecraft;

import com.shiver.mmceu.client.renderer.BlockModelHider;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BlockRendererDispatcher;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.IBlockAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockRendererDispatcher.class)
public class MixinBlockRendererDispatcher {
    @Inject(method = "renderBlock", at = @At("HEAD"), cancellable = true)
    private void mmceu$skipHidden(
            IBlockState state,
            BlockPos pos,
            IBlockAccess world,
            BufferBuilder buffer,
            CallbackInfoReturnable<Boolean> result) {
        if (world instanceof ChunkCache && BlockModelHider.CLIENT.isHidden(pos.getX(), pos.getY(), pos.getZ())) {
            result.setReturnValue(false);
        }
    }
}
