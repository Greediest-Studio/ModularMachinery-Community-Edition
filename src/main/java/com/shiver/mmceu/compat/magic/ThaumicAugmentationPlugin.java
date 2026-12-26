package com.shiver.mmceu.compat.magic;

import com.shiver.mmceu.api.hatch.*;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import thecodex6824.thaumicaugmentation.api.impetus.CapabilityImpetusStorage;
import thecodex6824.thaumicaugmentation.api.impetus.IImpetusStorage;

public final class ThaumicAugmentationPlugin extends MagicPlugin {
    public ThaumicAugmentationPlugin() {
        super("thaumicaugmentation", "impetus");
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        pair(registry, "impetus", Math.max(1, MMCEUConfig.current.hatches.impetusCapacity), Port::new);
    }

    private static final class Port implements HatchBehavior {
        private Adapter storage;

        @Override
        public <T> T getCapability(HatchContext ctx, Capability<T> cap, EnumFacing side) {
            if (cap == null || cap != CapabilityImpetusStorage.IMPETUS_STORAGE) {
                return null;
            }
            if (storage == null) {
                storage = new Adapter(ctx);
            }
            return storage.cast();
        }
    }

    private static final class Adapter implements IImpetusStorage {
        private final HatchContext ctx;
        private final MagicBuffer buffer;

        Adapter(HatchContext ctx) {
            this.ctx = ctx;
            buffer = (MagicBuffer) ctx.behavior(StorageBehavior.class).handler();
        }

        <T> T cast() {
            return CapabilityImpetusStorage.IMPETUS_STORAGE.cast(this);
        }

        public long receiveEnergy(long n, boolean simulate) {
            return canReceive() ? buffer.fill("", n, simulate) : 0;
        }

        public long extractEnergy(long n, boolean simulate) {
            return canExtract() ? buffer.drain("", n, simulate) : 0;
        }

        public long getEnergyStored() {
            return buffer.amount();
        }

        public long getMaxEnergyStored() {
            return buffer.capacity();
        }

        public boolean canReceive() {
            return ctx.ioRole() == HatchRole.INPUT;
        }

        public boolean canExtract() {
            return ctx.ioRole() == HatchRole.OUTPUT;
        }
    }
}
