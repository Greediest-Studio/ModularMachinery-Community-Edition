package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.hatch.HatchRegistry;
import net.minecraft.util.EnumFacing;
import vazkii.botania.api.mana.IManaPool;

public final class BotaniaPlugin extends MagicPlugin {
    public BotaniaPlugin() { super("botania", "mana"); }
    @Override public void registerHatches(HatchRegistry registry) { pair(registry, "mana", 1000000, Pool::new); }
    private static final class Pool extends Exchange {
        @Override void exchange(HatchContext ctx, boolean input) {
            for (EnumFacing face : EnumFacing.values()) {
                if (!(ctx.neighbor(face) instanceof IManaPool pool)) continue;
                int before = pool.getCurrentMana();
                int n = (int) Math.min(1000, input ? Math.min(before, buffer.space()) : buffer.stored(""));
                if (n <= 0 || (!input && pool.isFull())) continue;
                pool.recieveMana(input ? -n : n);
                int delta = pool.getCurrentMana() - before;
                if (input) buffer.fill("", -delta, false);
                else buffer.drain("", delta, false);
            }
        }
    }
}
