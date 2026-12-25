package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchBehavior;

/** Implemented by ME transfer behaviors that support returning residual buffers to the AE2 network. */
public interface MEFlushable extends HatchBehavior {
    boolean flushResidualsToNetwork();
}
