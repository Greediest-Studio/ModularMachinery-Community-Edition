package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.machine.TileController;

public interface ITopSectionProvider {
    int priority();

    default void appendController(TileController tile, TopContext context, TopLineSink out) {}

    default void appendHatch(TileHatch tile, TopContext context, TopLineSink out) {}
}
