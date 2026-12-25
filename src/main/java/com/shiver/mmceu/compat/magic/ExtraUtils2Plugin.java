package com.shiver.mmceu.compat.magic;

import com.rwtema.extrautils2.power.Freq;
import com.rwtema.extrautils2.power.IPower;
import com.rwtema.extrautils2.power.IWorldPowerMultiplier;
import com.rwtema.extrautils2.power.PowerManager;
import com.rwtema.extrautils2.tile.TileRainbowGenerator;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.hatch.HatchRegistry;
import java.util.Collection;
import java.util.Collections;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

public final class ExtraUtils2Plugin extends MagicPlugin {
    public ExtraUtils2Plugin() {
        super("extrautils2", "grid_power", "rainbow");
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(registry, "grid_power", 1000000, Grid::new);
        pair(registry, "rainbow", 1, Grid::new);
    }

    private static final class Grid extends Exchange {
        int frequency;
        boolean bound;
        private Node node;

        @Override
        public void onPlaced(HatchContext ctx, EntityLivingBase placer) {
            if (placer instanceof EntityPlayerMP player) {
                frequency = Freq.getBasePlayerFreq(player);
                bound = true;
                ctx.markDirty();
            }
        }

        @Override
        public void writeToNbt(HatchContext ctx, NBTTagCompound tag) {
            if (bound) {
                tag.setInteger("Frequency", frequency);
            }
        }

        @Override
        public void readFromNbt(HatchContext ctx, NBTTagCompound tag) {
            bound = tag.hasKey("Frequency");
            frequency = tag.getInteger("Frequency");
        }

        @Override
        public void onUnload(HatchContext ctx) {
            if (node != null) {
                node.unregister();
            }
            node = null;
        }

        @Override
        void exchange(HatchContext ctx, boolean input) {
            if (!bound) {
                return;
            }
            PowerManager.PowerFreq grid = PowerManager.instance.getPowerFreqRaw(frequency);
            if (buffer.type.detector) {
                Collection<TileRainbowGenerator> generators =
                        grid == null ? null : grid.getSubTypes(TileRainbowGenerator.rainbowGenerators);
                boolean active = generators != null && generators.stream().anyMatch(generator -> generator.providing);
                buffer.detect(active ? Collections.singleton("") : Collections.emptySet());
                return;
            }
            if (node == null) {
                node = new Node(ctx, frequency);
                node.register();
            }
            if (node.power > 0 && grid != null && grid.isPowered()) {
                buffer.fill("", (long) node.power, false);
            }
            long available = grid == null ? 0 : (long) (grid.getPowerCreated() - grid.getPowerDrain() + node.power);
            float next = input ? Math.min(buffer.space(), Math.max(0, available)) : -buffer.drain("", 1000000, false);
            if (node.power != next) {
                node.power = next;
                node.markDirty();
            }
        }
    }

    private static final class Node implements IPower {
        private final HatchContext ctx;
        private final int frequency;
        float power;

        Node(HatchContext ctx, int frequency) {
            this.ctx = ctx;
            this.frequency = frequency;
        }

        void register() {
            PowerManager.instance.addPowerHandler(this);
        }

        void unregister() {
            PowerManager.instance.removePowerHandler(this);
        }

        void markDirty() {
            PowerManager.instance.markDirty(this);
        }

        public float getPower() {
            return power;
        }

        public IWorldPowerMultiplier getMultiplier() {
            return IWorldPowerMultiplier.CONSTANT;
        }

        public int frequency() {
            return frequency;
        }

        public void powerChanged(boolean powered) {}

        public World world() {
            return ctx.world();
        }

        public String getName() {
            return "mmceu:grid_power";
        }

        public boolean isLoaded() {
            return world() != null && world().isBlockLoaded(ctx.pos());
        }

        public BlockPos getLocation() {
            return ctx.pos();
        }
    }
}
