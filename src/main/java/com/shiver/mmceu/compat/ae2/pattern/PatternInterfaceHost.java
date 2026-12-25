package com.shiver.mmceu.compat.ae2.pattern;

import appeng.api.networking.*;
import appeng.helpers.IInterfaceHost;
import appeng.tile.inventory.AppEngInternalInventory;
import com.shiver.mmceu.hatch.TileHatch;
import java.util.*;

public interface PatternInterfaceHost extends IInterfaceHost, IGridHost {
    TileHatch hatch();

    AppEngInternalInventory patternInventory();

    default MEPatternProviderBehavior provider() {
        return hatch().behavior(MEPatternProviderBehavior.class);
    }

    default String terminalName() {
        return hatch().spec().id().toString();
    }

    static IMachineSet includeProviders(IGrid grid, Class<? extends IGridHost> type) {
        IMachineSet base = grid.getMachines(type);
        IMachineSet providers = grid.getMachines(PatternProviderTile.class);
        if (providers.isEmpty()) {
            return base;
        }
        return new IMachineSet() {
            @Override
            public Class<? extends IGridHost> getMachineClass() {
                return type;
            }

            @Override
            public int size() {
                return base.size() + providers.size();
            }

            @Override
            public boolean isEmpty() {
                return size() == 0;
            }

            @Override
            public boolean contains(Object value) {
                return base.contains(value) || providers.contains(value);
            }

            @Override
            public Iterator<IGridNode> iterator() {
                return com.google.common.collect.Iterators.concat(base.iterator(), providers.iterator());
            }
        };
    }
}
