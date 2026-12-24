package com.shiver.mmceu.api.hatch;

@FunctionalInterface
public interface RevisionListener {
    void onHatchChanged(long newRevision, int resourceMask);
}
