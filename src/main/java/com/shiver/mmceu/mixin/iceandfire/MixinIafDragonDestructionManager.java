package com.shiver.mmceu.mixin.iceandfire;

import com.github.alexthe666.iceandfire.entity.IafDragonDestructionManager;
import com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput;
import com.shiver.mmceu.compat.iceandfire.DragonBreathType;
import com.shiver.mmceu.compat.iceandfire.IDragonBreathAcceptor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(value = IafDragonDestructionManager.class, remap = false)
public abstract class MixinIafDragonDestructionManager {
    private static boolean mmceu$handleFlame(Object obj, DragonBreathType type) {
        if (obj instanceof IDragonBreathAcceptor acceptor) {
            acceptor.onHitWithFlame(type);
        }
        return obj instanceof TileEntityDragonforgeInput;
    }

    @Redirect(
            method =
                    "destroyAreaFire(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lcom/github/alexthe666/iceandfire/entity/EntityDragonBase;Z)V",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 0),
            remap = false)
    private static boolean mmceu$fireBreathFirst(Object obj, Class<?> originalClass) {
        return mmceu$handleFlame(obj, DragonBreathType.FIRE);
    }

    @Redirect(
            method =
                    "destroyAreaFire(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lcom/github/alexthe666/iceandfire/entity/EntityDragonBase;Z)V",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 2),
            remap = false)
    private static boolean mmceu$fireBreathSecond(Object obj, Class<?> originalClass) {
        return mmceu$handleFlame(obj, DragonBreathType.FIRE);
    }

    @Redirect(
            method =
                    "destroyAreaIce(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lcom/github/alexthe666/iceandfire/entity/EntityDragonBase;)V",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 0),
            remap = false)
    private static boolean mmceu$iceBreathFirst(Object obj, Class<?> originalClass) {
        return mmceu$handleFlame(obj, DragonBreathType.ICE);
    }

    @Redirect(
            method =
                    "destroyAreaIce(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lcom/github/alexthe666/iceandfire/entity/EntityDragonBase;)V",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 2),
            remap = false)
    private static boolean mmceu$iceBreathSecond(Object obj, Class<?> originalClass) {
        return mmceu$handleFlame(obj, DragonBreathType.ICE);
    }

    @Redirect(
            method =
                    "destroyAreaLightning(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lcom/github/alexthe666/iceandfire/entity/EntityDragonBase;)V",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 0),
            remap = false)
    private static boolean mmceu$lightningBreathFirst(Object obj, Class<?> originalClass) {
        return mmceu$handleFlame(obj, DragonBreathType.LIGHTNING);
    }

    @Redirect(
            method =
                    "destroyAreaLightning(Lnet/minecraft/world/World;Lnet/minecraft/util/math/BlockPos;Lcom/github/alexthe666/iceandfire/entity/EntityDragonBase;)V",
            at =
                    @At(
                            value = "CONSTANT",
                            args = "classValue=com.github.alexthe666.iceandfire.entity.tile.TileEntityDragonforgeInput",
                            ordinal = 2),
            remap = false)
    private static boolean mmceu$lightningBreathSecond(Object obj, Class<?> originalClass) {
        return mmceu$handleFlame(obj, DragonBreathType.LIGHTNING);
    }
}
