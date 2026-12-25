package com.shiver.mmceu.api.hatch;

import javax.annotation.Nullable;

@FunctionalInterface
public interface ChangeSource {
    void setChangeListener(@Nullable Runnable listener);
}
