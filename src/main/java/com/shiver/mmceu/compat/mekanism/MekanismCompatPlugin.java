package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.GasTankInfo;
import mekanism.api.gas.IGasHandler;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;

public final class MekanismCompatPlugin implements ICompatPlugin {
    public static final GasResourceType GAS = new GasResourceType();
    private static final StorageBehavior.NbtCodec<FlatGasStorage> CODEC =
            new StorageBehavior.NbtCodec<FlatGasStorage>() {
                @Override
                public void write(FlatGasStorage storage, NBTTagCompound tag) {
                    storage.writeToNbt(tag);
                }

                @Override
                public void read(FlatGasStorage storage, NBTTagCompound tag) {
                    storage.readFromNbt(tag);
                }
            };

    @Override
    public String modId() {
        return "mekanism";
    }

    @Override
    public void registerResources(ResourceTypeRegistry resources) {
        resources.register(GAS);
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        family(registry, HatchTier.TINY, 100);
        family(registry, HatchTier.SMALL, 400);
        family(registry, HatchTier.NORMAL, 1000);
        family(registry, HatchTier.REINFORCED, 2000);
        family(registry, HatchTier.BIG, 4500);
        family(registry, HatchTier.HUGE, 8000);
        family(registry, HatchTier.LUDICROUS, 16000);
        family(registry, HatchTier.ULTIMATE, 32000);
        family(registry, HatchTier.INSANE, 64000);
    }

    public static HatchBehavior gasStorage(int tanks, int capacity, boolean oneGasOneSlot) {
        return StorageBehaviors.custom(GAS, () -> new FlatGasStorage(tanks, capacity, oneGasOneSlot), CODEC)
                .internalOnly();
    }

    public static HatchBehavior gasCapability() {
        return new GasCapability();
    }

    private static void family(HatchRegistry registry, HatchTier tier, int capacity) {
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            String prefix = role == HatchRole.INPUT ? "gas_input_" : "gas_output_";
            HatchSpec.Builder builder = HatchSpec.builder(prefix + tier.getName())
                    .role(role)
                    .tier(tier)
                    .resource(GAS)
                    .behavior(gasStorage(1, capacity, true))
                    .behavior(gasCapability())
                    .tooltip("tooltip.fluidhatch.tank.info", capacity)
                    .tooltip("tooltip.fluidhatch.tank.mek")
                    .guiSchema(HatchGuiSchema.singleBarWithHeader());
            if (role == HatchRole.INPUT) {
                com.shiver.mmceu.hatch.behavior.GroupInputBehavior.addTo(builder);
            }
            registry.register(builder.build());
        }
    }

    private static final class GasCapability implements HatchBehavior, IGasHandler {
        private HatchContext host;
        private FlatGasStorage storage;

        @Override
        public GasCapability newInstance() {
            return new GasCapability();
        }

        @Override
        public void onAttach(HatchContext ctx) {
            host = ctx;
            storage =
                    GAS.handlerClass().cast(ctx.behavior(StorageBehavior.class).handler());
        }

        @Override
        public <T> T getCapability(HatchContext ctx, Capability<T> cap, EnumFacing side) {
            if (cap == null || cap != Capabilities.GAS_HANDLER_CAPABILITY) {
                return null;
            }
            return Capabilities.GAS_HANDLER_CAPABILITY.cast(this);
        }

        @Override
        public GasTankInfo[] getTankInfo() {
            return storage.getTankInfo();
        }

        @Override
        public boolean canReceiveGas(EnumFacing side, Gas gas) {
            return host.ioRole() != HatchRole.OUTPUT && storage.canReceiveGas(side, gas);
        }

        @Override
        public boolean canDrawGas(EnumFacing side, Gas gas) {
            return host.ioRole() != HatchRole.INPUT && storage.canDrawGas(side, gas);
        }

        @Override
        public int receiveGas(EnumFacing side, GasStack stack, boolean execute) {
            return host.ioRole() == HatchRole.OUTPUT ? 0 : storage.receiveGas(side, stack, execute);
        }

        @Override
        public GasStack drawGas(EnumFacing side, int amount, boolean execute) {
            return host.ioRole() == HatchRole.INPUT ? null : storage.drawGas(side, amount, execute);
        }
    }
}
