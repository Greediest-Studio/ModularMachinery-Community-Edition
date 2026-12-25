package com.shiver.mmceu.structure.compiled;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;

public enum HorizontalRotation {
    NORTH(EnumFacing.NORTH, Rotation.NONE),
    WEST(EnumFacing.WEST, Rotation.COUNTERCLOCKWISE_90),
    SOUTH(EnumFacing.SOUTH, Rotation.CLOCKWISE_180),
    EAST(EnumFacing.EAST, Rotation.CLOCKWISE_90);

    public final EnumFacing facing;
    public final Rotation rotation;

    HorizontalRotation(EnumFacing facing, Rotation rotation) {
        this.facing = facing;
        this.rotation = rotation;
    }

    public static HorizontalRotation of(EnumFacing facing) {
        switch (facing) {
            case NORTH:
                return NORTH;
            case WEST:
                return WEST;
            case SOUTH:
                return SOUTH;
            case EAST:
                return EAST;
            default:
                throw new IllegalArgumentException("Expected a horizontal facing");
        }
    }

    public int x(int x, int z) {
        switch (this) {
            case WEST:
                return z;
            case SOUTH:
                return -x;
            case EAST:
                return -z;
            default:
                return x;
        }
    }

    public int z(int x, int z) {
        switch (this) {
            case WEST:
                return -x;
            case SOUTH:
                return -z;
            case EAST:
                return x;
            default:
                return z;
        }
    }

    public HorizontalRotation inverse() {
        return this == WEST ? EAST : this == EAST ? WEST : this;
    }

    public BlockPos toWorld(BlockPos origin, int x, int y, int z) {
        return origin.add(x(x, z), y, z(x, z));
    }

    public BlockPos toLocal(BlockPos origin, BlockPos world) {
        int x = world.getX() - origin.getX(), z = world.getZ() - origin.getZ();
        HorizontalRotation inverse = inverse();
        return new BlockPos(inverse.x(x, z), world.getY() - origin.getY(), inverse.z(x, z));
    }
}
