package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.compat.ae2.MEGridNodeBehavior;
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

    @Override
    public boolean online() {
        if (host instanceof MEHatchTile tile) {
            return tile.getProxy().isActive();
        }
        return host.behavior(MEGridNodeBehavior.class).online();
    }

    @Override
    protected int pushToNetwork(ItemStack offer) {
        if (!online()) {
            return 0;
        }
        var endpoint = host.behavior(MEGridNodeBehavior.class).endpoint();
        return endpoint == null ? 0 : endpoint.pushItem(offer);
    }
}
