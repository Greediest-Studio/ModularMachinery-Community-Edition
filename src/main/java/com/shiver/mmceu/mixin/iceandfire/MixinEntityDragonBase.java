package com.shiver.mmceu.mixin.iceandfire;

import com.github.alexthe666.iceandfire.entity.EntityDragonBase;
import com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput;
import com.shiver.mmceu.compat.iceandfire.IDragonBreathAcceptor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(value = EntityDragonBase.class, remap = false)
public abstract class MixinEntityDragonBase {
    @Redirect(
            method = "updateBurnTarget",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 0),
            remap = false)
    private boolean mmceu$allowDragonBreathAcceptor(Object obj, Class<?> originalClass) {
        return obj instanceof TileEntityDragonforgeInput || obj instanceof IDragonBreathAcceptor;
    }
}
