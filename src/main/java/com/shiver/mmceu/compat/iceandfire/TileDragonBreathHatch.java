package com.shiver.mmceu.compat.iceandfire;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatchTickable;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class TileDragonBreathHatch extends TileHatchTickable implements IDragonBreathAcceptor {
    public TileDragonBreathHatch() {}

    public TileDragonBreathHatch(HatchSpec spec) {
        super(spec);
    }

    @Override
    public boolean shouldRefresh(World world, BlockPos pos, IBlockState oldState, IBlockState newState) {
        return oldState.getBlock() != newState.getBlock();
    }

    @Override
    public void lureDragons() {
        IceAndFirePlugin.DragonBreathBehavior behavior = behavior(IceAndFirePlugin.DragonBreathBehavior.class);
        if (behavior != null) {
            behavior.lureDragons();
        }
    }

    @Override
    public void onHitWithFlame(DragonBreathType type) {
        IceAndFirePlugin.DragonBreathBehavior behavior = behavior(IceAndFirePlugin.DragonBreathBehavior.class);
        if (behavior != null) {
            behavior.onHitWithFlame(type);
        }
    }
}
