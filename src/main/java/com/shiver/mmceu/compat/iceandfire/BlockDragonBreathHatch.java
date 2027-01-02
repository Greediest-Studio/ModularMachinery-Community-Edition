package com.shiver.mmceu.compat.iceandfire;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.BlockHatch;
import net.minecraft.block.properties.PropertyEnum;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class BlockDragonBreathHatch extends BlockHatch {
    public static final PropertyEnum<DragonBreathType> DRAGON_TYPE =
            PropertyEnum.create("dragon_type", DragonBreathType.class);

    public BlockDragonBreathHatch(HatchSpec spec) {
        super(spec);
        setDefaultState(blockState.getBaseState().withProperty(DRAGON_TYPE, DragonBreathType.EMPTY));
    }

    @Override
    public boolean usesDefaultStateMapper() {
        return true;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, DRAGON_TYPE);
    }

    @Override
    public IBlockState withRotation(IBlockState state, Rotation rotation) {
        return state;
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(DRAGON_TYPE).ordinal();
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        DragonBreathType[] values = DragonBreathType.values();
        return getDefaultState().withProperty(DRAGON_TYPE, values[Math.floorMod(meta, values.length)]);
    }

    @Override
    public IBlockState getStateForPlacement(
            World world, BlockPos pos, EnumFacing side, float x, float y, float z, int meta, EntityLivingBase placer) {
        return getDefaultState();
    }
}
