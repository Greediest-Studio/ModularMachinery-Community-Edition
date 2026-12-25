package com.shiver.mmceu.compat.ae2.pattern;

import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.TileHatchStatic;

public final class PatternMirrorTile extends TileHatchStatic {
    public PatternMirrorTile() {}

    public PatternMirrorTile(HatchSpec spec) {
        super(spec);
    }

    @Override
    public long physicalHatchId() {
        MEPatternMirrorBehavior mirror = behavior(MEPatternMirrorBehavior.class);
        if (mirror != null) {
            TileHatch provider = mirror.resolveProvider(this);
            if (provider != null) {
                return provider.physicalHatchId();
            }
        }
        return super.physicalHatchId();
    }
}
