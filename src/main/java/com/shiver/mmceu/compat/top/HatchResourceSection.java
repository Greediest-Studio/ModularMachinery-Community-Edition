package com.shiver.mmceu.compat.top;

import com.shiver.mmceu.api.resource.ResourceTopFormatter;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.hatch.TileHatch;
import com.shiver.mmceu.hatch.behavior.UpgradeBehavior;
import com.shiver.mmceu.hatch.resource.BuiltinResources;

import java.util.ArrayList;
import java.util.List;

import static com.shiver.mmceu.compat.top.TopLang.loc;

public final class HatchResourceSection implements ITopSectionProvider {
    public int priority() { return 40; }
    @Override public void appendHatch(TileHatch tile, TopContext ctx, TopLineSink out) {
        out.line(loc(TopLang.hatchBlockKey(tile.spec().id())) + " (" + loc(TopLang.roleKey(tile.ioRole())) + ")");
        for (ResourceType<?, ?, ?> type : tile.spec().resources()) append(tile, type, out);
        UpgradeBehavior upgrade = tile.behavior(UpgradeBehavior.class);
        if (upgrade != null) BuiltinResources.ITEM.topFormatter().format(upgrade.handler(), out::line);
    }
    private static <H> void append(TileHatch tile, ResourceType<?, ?, H> type, TopLineSink out) {
        ResourceTopFormatter<H> formatter = type.topFormatter();
        if (formatter == null) { out.line(type.id().toString()); return; }
        List<H> handlers = new ArrayList<>();
        tile.collectResourceHandlers(type, handlers);
        for (H handler : handlers) formatter.format(handler, out::line);
    }
}
