package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import com.shiver.mmceu.hatch.behavior.MufflerBehavior;
import net.minecraft.item.ItemStack;

/** ME 消声仓行为：在线时优先将副产物直接注入 ME 网络，离线时回退到本地缓存。 */
public final class MEMufflerBehavior extends MufflerBehavior {
    public MEMufflerBehavior() {
        super(Size.ME);
    }

    @Override
    public MEMufflerBehavior newInstance() {
        return new MEMufflerBehavior();
    }

    private MEGridNodeBehavior node;
    private long lastLocal = -1, lastNetwork;
    private boolean empty;

    @Override
    public void onAttach(HatchContext ctx) {
        super.onAttach(ctx);
        node = ctx.behavior(MEGridNodeBehavior.class);
    }

    @Override
    public boolean online() {
        return node != null && node.online();
    }

    @Override
    protected int pushToNetwork(ItemStack offer) {
        var endpoint = node == null ? null : node.endpoint();
        return endpoint == null ? 0 : endpoint.pushItem(offer);
    }

    @Override
    public void onTick(HatchContext ctx) {
        super.onTick(ctx);
        long local = handler().getRevision();
        if (node == null || local == lastLocal && (empty || lastNetwork == node.version())) {
            return;
        }
        var endpoint = node.endpoint();
        if (endpoint == null) {
            return;
        }
        // Snapshot before the pass. Any progress or concurrent notification wakes the next tick.
        lastLocal = local;
        lastNetwork = node.version();
        ctx.batchChanges(() -> drain(endpoint));
    }

    private void drain(MENetworkTransferEndpoint endpoint) {
        empty = true;
        for (int i = 0; i < handler().getSlots(); i++) {
            ItemStack stack = handler().getSlotDirect(i);
            if (stack.isEmpty()) {
                continue;
            }
            empty = false;
            int moved = endpoint.pushItem(stack.copy());
            if (moved > 0) {
                handler().shrinkSlot(i, Math.min(stack.getCount(), moved));
            }
        }
    }
}
