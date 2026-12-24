package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.hatch.HatchRegistry;
import de.ellpeck.naturesaura.api.aura.chunk.IAuraChunk;

public final class NaturesAuraPlugin extends MagicPlugin {
    public NaturesAuraPlugin() { super("naturesaura", "aura"); }
    @Override public void registerHatches(HatchRegistry registry) { pair(registry, "aura", 1000, Ambient::new); }

    private static final class Ambient extends Exchange {
        static final int UNIT = 100000;
        @Override void exchange(HatchContext ctx, boolean input) {
            IAuraChunk chunk = IAuraChunk.getAuraChunk(ctx.world(), ctx.pos());
            if (chunk == null || chunk.getType() == null) return;
            String key = chunk.getType().getName().toString();
            if (input && buffer.space() > 0) {
                int moved = chunk.drainAura(ctx.pos(), UNIT);
                if (moved == UNIT) buffer.fill(key, 1, false);
                else if (moved > 0) chunk.storeAura(ctx.pos(), moved);
            } else if (!input && buffer.stored(key) > 0) {
                int moved = chunk.storeAura(ctx.pos(), UNIT);
                if (moved == UNIT) buffer.drain(key, 1, false);
                else if (moved > 0) chunk.drainAura(ctx.pos(), moved);
            }
        }
    }
}
