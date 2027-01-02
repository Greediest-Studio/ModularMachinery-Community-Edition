package com.shiver.mmceu.compat.magic.bloodmagic;

import WayofTime.bloodmagic.entity.projectile.EntityMeteor;
import com.shiver.mmceu.hatch.TileHatch;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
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
    private static final String TAG_SPAWN_POS = "MMCESpawnPos";
    private static final String TAG_OWNER_POS = "MMCEOwnerPos";

    @Nullable
    private BlockPos spawnPosition;

    @Nullable
    private BlockPos ownerPos;

    @Nullable
    private Runnable onHitAction;

    private boolean notifiedOwner;

    public EntityImprovedMeteor(World world) {
        super(world);
    }

    public EntityImprovedMeteor(
            World world,
            double x,
            double z,
            BlockPos spawnPosition,
            @Nullable BlockPos ownerPos,
            @Nullable Runnable onHitAction) {
        super(world, x, SPAWN_Y, z, VEL_X, VEL_Y, VEL_Z, RADIUS_MODIFIER, EXPLOSION_MODIFIER, FILLER_CHANCE);
        this.spawnPosition = spawnPosition;
        this.ownerPos = ownerPos;
        this.onHitAction = onHitAction;
    }

    @Nullable
    public BlockPos spawnPosition() {
        return spawnPosition;
    }

    @Nullable
    public BlockPos ownerPos() {
        return ownerPos;
    }

    private void notifyOwnerOnce() {
        if (notifiedOwner || world == null || world.isRemote) {
            return;
        }
        notifiedOwner = true;
        if (onHitAction != null) {
            onHitAction.run();
            return;
        }
        if (ownerPos != null && world.isBlockLoaded(ownerPos)) {
            TileEntity te = world.getTileEntity(ownerPos);
            if (te instanceof TileHatch hatch) {
                MeteorBehavior behavior = hatch.behavior(MeteorBehavior.class);
                if (behavior != null) {
                    behavior.onMeteorFinished(getUniqueID());
                }
            }
        }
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
            notifyOwnerOnce();
        }
    }

    @Override
    public void setDead() {
        super.setDead();
        notifyOwnerOnce();
    }

    @Override
    public void onKillCommand() {
        super.onKillCommand();
        notifyOwnerOnce();
    }

    @Override
    public void writeEntityToNBT(NBTTagCompound compound) {
        super.writeEntityToNBT(compound);
        if (spawnPosition != null) {
            compound.setLong(TAG_SPAWN_POS, spawnPosition.toLong());
        }
        if (ownerPos != null) {
            compound.setLong(TAG_OWNER_POS, ownerPos.toLong());
        }
    }

    @Override
    public void readEntityFromNBT(NBTTagCompound compound) {
        super.readEntityFromNBT(compound);
        spawnPosition = compound.hasKey(TAG_SPAWN_POS) ? BlockPos.fromLong(compound.getLong(TAG_SPAWN_POS)) : null;
        ownerPos = compound.hasKey(TAG_OWNER_POS) ? BlockPos.fromLong(compound.getLong(TAG_OWNER_POS)) : null;
    }
}
