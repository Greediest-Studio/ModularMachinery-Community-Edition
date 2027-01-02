package com.shiver.mmceu.compat.magic.bloodmagic;

import WayofTime.bloodmagic.entity.projectile.EntityMeteor;
import javax.annotation.Nullable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.World;

public final class EntityImprovedMeteor extends EntityMeteor {
    public static final double SPAWN_Y = 260.0D;
    private static final double VEL_X = 0.0D;
    private static final double VEL_Y = -0.1D;
    private static final double VEL_Z = 0.0D;
    private static final double RADIUS_MODIFIER = 1.0D;
    private static final double EXPLOSION_MODIFIER = 0.0D;
    private static final double FILLER_CHANCE = 0.0D;

    @Nullable
    private BlockPos spawnPosition;

    @Nullable
    private Runnable onHitAction;

    public EntityImprovedMeteor(World world) {
        super(world);
    }

    public EntityImprovedMeteor(
            World world, double x, double z, BlockPos spawnPosition, @Nullable Runnable onHitAction) {
        super(world, x, SPAWN_Y, z, VEL_X, VEL_Y, VEL_Z, RADIUS_MODIFIER, EXPLOSION_MODIFIER, FILLER_CHANCE);
        this.spawnPosition = spawnPosition;
        this.onHitAction = onHitAction;
    }

    @Override
    protected void onImpact(RayTraceResult result) {
        if (result == null || result.typeOfHit != RayTraceResult.Type.BLOCK) {
            return;
        }
        if (!world.isRemote) {
            BlockPos target = spawnPosition != null ? spawnPosition : getPosition();
            generateMeteor(target);
            setDead();
            if (onHitAction != null) {
                onHitAction.run();
            }
        }
    }

    @Override
    public void onKillCommand() {
        super.onKillCommand();
        if (onHitAction != null) {
            onHitAction.run();
        }
    }
}
