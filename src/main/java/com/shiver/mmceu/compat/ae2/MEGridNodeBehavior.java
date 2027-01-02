package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.ResourceMask;
import com.shiver.mmceu.compat.ae2.pattern.MEPatternProviderBehavior;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTTagCompound;

public final class MEGridNodeBehavior implements HatchBehavior {
    public enum Connection {
        BUS(true, true, true, false, false),
        ESSENTIA_BUS(true, false, false, true, true),
        PASSIVE_ITEM_OUTPUT(false, false, false, true, false);
        public final boolean requiresChannel, poweredInsert, gasBridge, displayBlock, essentiaBridge;

        Connection(
                boolean requiresChannel,
                boolean poweredInsert,
                boolean gasBridge,
                boolean displayBlock,
                boolean essentiaBridge) {
            this.requiresChannel = requiresChannel;
            this.poweredInsert = poweredInsert;
            this.gasBridge = gasBridge;
            this.displayBlock = displayBlock;
            this.essentiaBridge = essentiaBridge;
        }
    }

    private final Connection connection;

    public MEGridNodeBehavior() {
        this(Connection.BUS);
    }

    public MEGridNodeBehavior(Connection connection) {
        this.connection = java.util.Objects.requireNonNull(connection);
    }

    public Connection connection() {
        return connection;
    }

    private HatchContext host;
    private MEGridBridge bridge;
    private MENetworkTransferEndpoint endpoint;
    private boolean power, channels, patternsDirty;
    private long version;

    @Override
    public MEGridNodeBehavior newInstance() {
        return new MEGridNodeBehavior(connection);
    }

    @Override
    public void onAttach(HatchContext ctx) {
        host = ctx;
    }

    @Override
    public void onUnload(HatchContext ctx) {
        detach();
    }

    public boolean powered() {
        return bridge != null && power;
    }

    public boolean online() {
        return power && channels && bridge != null;
    }

    public long version() {
        return version;
    }

    @Nullable
    public MENetworkTransferEndpoint endpoint() {
        return online() ? endpoint : null;
    }

    public void connect(MEGridBridge bridge, MENetworkTransferEndpoint endpoint) {
        detach();
        this.bridge = java.util.Objects.requireNonNull(bridge);
        this.endpoint = java.util.Objects.requireNonNull(endpoint);
        endpoint.setChangeListener(this::onStorageChanged);
        power = bridge.powered();
        channels = bridge.hasChannels();
        patternsDirty = host.behavior(MEPatternProviderBehavior.class) != null;
        topologyChanged();
    }

    public void disconnect() {
        if (bridge == null) {
            return;
        }
        detach();
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    private void detach() {
        if (endpoint != null) {
            endpoint.setChangeListener(null);
        }
        if (bridge != null) {
            version++;
        }
        bridge = null;
        endpoint = null;
        power = channels = false;
    }

    public void onPowerChanged(boolean value) {
        if (power == value) {
            return;
        }
        power = value;
        topologyChanged();
    }

    public void onChannelsChanged(boolean value) {
        if (channels == value) {
            return;
        }
        channels = value;
        topologyChanged();
    }

    public void onStorageChanged() {
        version++;
    }

    private void topologyChanged() {
        version++;
        if (online() && patternsDirty) {
            publish();
        }
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    public void notifyPatternsChanged() {
        patternsDirty = true;
        if (online()) {
            publish();
        }
        host.notifyContentChanged(ResourceMask.CONTROL);
    }

    @Override
    public void appendGuiStatus(HatchContext ctx, NBTTagCompound tag) {
        tag.setBoolean("MEOnline", online());
    }

    private void publish() {
        patternsDirty = false;
        bridge.notifyPatternsChanged();
    }
}
