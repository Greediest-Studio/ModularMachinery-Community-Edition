package com.shiver.mmceu.compat.ae2;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyGrid;
import appeng.api.networking.events.MENetworkCraftingPatternChange;

import javax.annotation.Nullable;
import java.util.Objects;

/** Bind a live node and forward its power and channel events to MEGridNodeBehavior. */
public final class AE2GridBridge implements MEGridBridge {
    private final IGridNode node;
    private final ICraftingProvider provider;

    public AE2GridBridge(IGridNode node, @Nullable ICraftingProvider provider) {
        this.node = Objects.requireNonNull(node);
        this.provider = provider;
    }

    @Override
    public boolean powered() {
        IGrid grid = node.getGrid();
        if (grid == null) return false;
        IEnergyGrid energy = grid.getCache(IEnergyGrid.class);
        return energy != null && energy.isNetworkPowered();
    }

    @Override public boolean hasChannels() { return node.meetsChannelRequirements(); }

    @Override
    public void notifyPatternsChanged() {
        IGrid grid = node.getGrid();
        if (grid != null && provider != null) grid.postEvent(new MENetworkCraftingPatternChange(provider, node));
    }
}
