package com.shiver.mmceu.compat.magic.naturesaura;

import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.compat.magic.LiveMagicBuffer;
import com.shiver.mmceu.compat.magic.MagicPlugin;
import com.shiver.mmceu.hatch.HatchRegistry;
import de.ellpeck.naturesaura.api.aura.chunk.IAuraChunk;
import net.minecraft.world.World;

public final class NaturesAuraPlugin extends MagicPlugin {
    public NaturesAuraPlugin() {
        super("naturesaura", "aura");
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(registry, "aura", 1000, Ambient::new);
    }

    public static final class Ambient extends Exchange {
        private LiveMagicBuffer.LiveBackend source;
        private LiveMagicBuffer liveBuffer;

        public Ambient() {}

        public Ambient(LiveMagicBuffer.LiveBackend source) {
            this.source = source;
        }

        @Override
        public void onAttach(HatchContext ctx) {
            super.onAttach(ctx);
            if (source == null) {
                source = new ChunkSource(ctx);
            }
            liveBuffer = (LiveMagicBuffer) buffer;
            liveBuffer.attach(source);
        }

        @Override
        protected void exchange(HatchContext ctx, boolean input) {
            if (liveBuffer != null) {
                liveBuffer.sample();
            }
        }
    }

    public abstract static class AuraSource implements LiveMagicBuffer.LiveBackend {
        static final int UNIT = 100_000;
        private static final int MAX_UNITS = Integer.MAX_VALUE / UNIT;
        private int raw;

        protected abstract int rawBalance();

        protected abstract int drainAura(int amount);

        protected abstract int storeAura(int amount);

        @Override
        public final long balance() {
            raw = rawBalance();
            return Math.floorDiv(raw, UNIT);
        }

        @Override
        public long minimumBalance() {
            return Math.floorDiv(raw, UNIT) - Math.min(MAX_UNITS, ((long) raw - Integer.MIN_VALUE) / UNIT);
        }

        @Override
        public long maximumBalance() {
            return Math.floorDiv(raw, UNIT) + Math.min(MAX_UNITS, ((long) Integer.MAX_VALUE - raw) / UNIT);
        }

        @Override
        public final void change(long delta) {
            int requested = Math.toIntExact(Math.multiplyExact(Math.abs(delta), UNIT));
            int moved = delta < 0 ? drainAura(requested) : storeAura(requested);
            if (moved == requested) {
                raw = Math.toIntExact(raw + delta * UNIT);
                return;
            }
            if (moved > 0) {
                int restored = delta < 0 ? storeAura(moved) : drainAura(moved);
                if (restored != moved) {
                    throw new IllegalStateException("Incomplete aura compensation");
                }
            }
            throw new IllegalStateException("Incomplete aura transfer");
        }
    }

    private static final class ChunkSource extends AuraSource {
        private final HatchContext host;

        ChunkSource(HatchContext host) {
            this.host = host;
        }

        private IAuraChunk chunk() {
            World world = host.world();
            return world != null && !world.isRemote && world.isBlockLoaded(host.pos())
                    ? IAuraChunk.getAuraChunk(world, host.pos())
                    : null;
        }

        @Override
        public String variant() {
            IAuraChunk chunk = chunk();
            return chunk == null || chunk.getType() == null
                    ? null
                    : chunk.getType().getName().toString();
        }

        @Override
        protected int rawBalance() {
            return IAuraChunk.getAuraInArea(host.world(), host.pos(), 1);
        }

        private IAuraChunk requireChunk() {
            IAuraChunk chunk = chunk();
            if (chunk == null) {
                throw new IllegalStateException("Aura chunk unavailable");
            }
            return chunk;
        }

        @Override
        protected int drainAura(int amount) {
            return requireChunk().drainAura(host.pos(), amount);
        }

        @Override
        protected int storeAura(int amount) {
            return requireChunk().storeAura(host.pos(), amount, false, false);
        }
    }
}
