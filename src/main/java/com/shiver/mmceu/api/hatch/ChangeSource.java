package com.shiver.mmceu.api.hatch;

import javax.annotation.Nullable;

/** Single owner callback. Install on attachment and clear on detachment. */
@FunctionalInterface
public interface ChangeSource {
    void setChangeListener(@Nullable Runnable listener);
}
