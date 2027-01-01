package com.shiver.mmceu.hatch;

import com.shiver.mmceu.api.hatch.HatchSpec;
import net.minecraft.util.ITickable;

public class TileHatchTickable extends TileHatch implements ITickable {
    public TileHatchTickable() {}

    public TileHatchTickable(HatchSpec spec) {
        super(spec);
    }

    @Override
    public void update() {
        tickBehaviors();
    }
}
