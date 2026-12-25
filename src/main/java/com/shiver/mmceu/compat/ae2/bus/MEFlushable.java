package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.api.hatch.HatchBehavior;

public interface MEFlushable extends HatchBehavior {
    boolean flushResidualsToNetwork();
}
