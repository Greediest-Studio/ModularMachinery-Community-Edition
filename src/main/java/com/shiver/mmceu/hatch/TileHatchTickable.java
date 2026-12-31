package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import net.minecraft.util.ITickable;

public class TileHatchTickable extends TileHatch implements ITickable {
    public TileHatchTickable() {}

    public TileHatchTickable(HatchSpec spec) {
        super(spec);
    }

    @Override
    public void update() {
        if (world != null && world.isRemote) {
            var muffler = behavior(MufflerBehavior.class);
            if (muffler != null) {
                muffler.clientTick();
            }
            return;
        }
        tickBehaviors();
    }
}
