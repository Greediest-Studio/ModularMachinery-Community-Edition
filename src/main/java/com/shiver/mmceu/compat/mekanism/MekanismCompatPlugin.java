package com.shiver.mmceu.compat.mekanism;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchContext;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.hatch.HatchTier;
import com.shiver.mmceu.compat.ICompatPlugin;
import com.shiver.mmceu.core.config.MMCEUConfig;
import com.shiver.mmceu.core.registry.ResourceTypeRegistry;
import com.shiver.mmceu.hatch.HatchRegistry;
import com.shiver.mmceu.hatch.behavior.GroupInputBehavior;
import com.shiver.mmceu.hatch.behavior.SelfCycleBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehavior;
import com.shiver.mmceu.hatch.behavior.StorageBehaviors;
import com.shiver.mmceu.hatch.builtin.BuiltinHatches;
import com.shiver.mmceu.hatch.resource.BuiltinResources;
import com.shiver.mmceu.hatch.resource.FluidResourceType;
import com.shiver.mmceu.hatch.storage.FlatFluidStorage;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import mekanism.api.gas.Gas;
import mekanism.api.gas.GasStack;
import mekanism.api.gas.GasTankInfo;
import mekanism.api.gas.IGasHandler;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.EnumFacing;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.fluids.capability.IFluidHandler;

public final class MekanismCompatPlugin implements ICompatPlugin {
    public static final GasResourceType GAS = new GasResourceType();
    public static final LaserResourceType LASER = LaserResourceType.INSTANCE;
    private static final StorageBehavior.NbtCodec<LaserResourceType.Storage> LASER_CODEC =
            new StorageBehavior.NbtCodec<LaserResourceType.Storage>() {
                @Override
                public void write(LaserResourceType.Storage storage, NBTTagCompound tag) {
                    storage.writeToNbt(tag);
                }

                @Override
                public void read(LaserResourceType.Storage storage, NBTTagCompound tag) {
                    storage.readFromNbt(tag);
                }
            };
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
        if (resources.ordinalOf(LASER) < 0) {
            resources.register(LASER);
        }
    }

    @Override
    public void registerHatches(HatchRegistry registry) {
        MMCEUConfig.HatchConfig cfg = MMCEUConfig.current.hatches;
        if (registry.getById("self_cycle_assembly_hatch") != null) {
            registry.replace(BuiltinHatches.selfCycle(true)
                    .resource(GAS)
                    .behavior(gasStorage(6, MMCEUConfig.current.processing.cycleTankCapacity, true))
                    .behavior(gasCapability())
                    .build());
        }
        for (HatchTier tier : MMCEUConfig.HatchConfig.FLUID_TIERS) {
            upgradeFluidFamily(registry, tier, cfg.fluidHatchSize(tier));
        }
        double laserCap = (double) Math.max(1L, cfg.laserCapacity);
        HatchSpec.Builder laser = HatchSpec.builder("laser_input")
                .role(HatchRole.INPUT)
                .fixedRole()
                .strength(2.0F, 10.0F)
                .model("blocklaserinput")
                .resource(LASER)
                .guiSchema(HatchGuiSchema.none())
                .behavior(StorageBehaviors.custom(LASER, () -> new LaserResourceType.Storage(laserCap), LASER_CODEC))
                .behavior(LaserCapability::new);
        GroupInputBehavior.addTo(laser);
        registry.register(laser.build());
    }

    public static HatchBehavior gasStorage(int tanks, int capacity, boolean oneGasOneSlot) {
        return StorageBehaviors.custom(GAS, () -> new FlatGasStorage(tanks, capacity, oneGasOneSlot), CODEC)
                .internalOnly()
                .withGuiStatus((gasStorage, tag) -> {
                    if (!tag.hasKey("TankCount")) {
                        tag.setInteger("TankCount", gasStorage.getTankCount());
                    }
                    for (int i = 0; i < gasStorage.getTankCount(); i++) {
                        GasStack gs = gasStorage.getTank(i);
                        if (gs != null && gs.getGas() != null && gs.amount > 0) {
                            tag.setLong("Capacity" + i, gasStorage.getCapacity());
                            tag.setString("Gas" + i, gs.getGas().getName());
                            tag.setLong("Amount" + i, gs.amount);
                        } else if (!tag.hasKey("Capacity" + i)) {
                            tag.setLong("Capacity" + i, gasStorage.getCapacity());
                        }
                    }
                });
    }

    public static HatchBehavior gasCapability() {
        return new GasCapability();
    }

    private static void upgradeFluidFamily(HatchRegistry registry, HatchTier tier, int capacity) {
        for (HatchRole role : new HatchRole[] {HatchRole.INPUT, HatchRole.OUTPUT}) {
            String id = "fluid_" + role.name().toLowerCase(Locale.ROOT) + "_" + tier.getName();
            if (registry.getById(id) == null) {
                continue;
            }
            HatchSpec.Builder builder = HatchSpec.builder(id)
                    .role(role)
                    .tier(tier)
                    .resource(BuiltinResources.FLUID)
                    .resource(GAS)
                    .behavior(StorageBehaviors.fluids(1, capacity, true))
                    .tooltip("tooltip.fluidhatch.tank.info", capacity)
                    .tooltip("tooltip.fluidhatch.tank.mek")
                    .guiSchema(HatchGuiSchema.singleFluidTank());
            if (role == HatchRole.INPUT) {
                GroupInputBehavior.addTo(builder);
            }
            builder.behavior(gasStorage(1, capacity, true)).behavior(gasCapability());
            registry.replace(builder.build());
        }
    }

    private static final class GasCapability implements HatchBehavior, IGasHandler {
        private FlatGasStorage storage;

        @Override
        public GasCapability newInstance() {
            return new GasCapability();
        }

        @Override
        public void onAttach(HatchContext ctx) {
            List<FlatGasStorage> gases = new ArrayList<>(1);
            ctx.collectResourceHandlers(GAS, gases);
            storage = gases.get(0);
            List<IFluidHandler> fluids = new ArrayList<>(1);
            ctx.collectResourceHandlers(BuiltinResources.FLUID, fluids);
            if (!fluids.isEmpty() && fluids.get(0) instanceof FlatFluidStorage fluidStorage) {
                if (ctx.behavior(SelfCycleBehavior.class) != null) {
                    // Each physical tank can hold a fluid or a gas, independently of the other five.
                    storage.setTankGuard((slot, gas, tx) -> {
                        var fluidsView = FluidResourceType.view(fluidStorage, tx);
                        if (fluidsView.getTankDirect(slot) != null) {
                            return false;
                        }
                        if (gas.hasFluid()) {
                            for (int i = 0; i < fluidsView.getTankCount(); i++) {
                                var f = fluidsView.getTankDirect(i);
                                if (f != null && f.getFluid() == gas.getFluid()) {
                                    return false;
                                }
                            }
                        }
                        return true;
                    });
                    fluidStorage.setTankGuard((slot, fluid, tx) -> {
                        var gasesView = GasResourceType.view(storage, tx);
                        if (gasesView.gasAt(slot) != null) {
                            return false;
                        }
                        for (int i = 0; i < gasesView.getTankCount(); i++) {
                            var gas = gasesView.gasAt(i);
                            if (gas != null && gas.hasFluid() && gas.getFluid() == fluid) {
                                return false;
                            }
                        }
                        return true;
                    });
                    return;
                }
                Object lock = new Object();
                fluidStorage.setExclusiveLock(lock);
                storage.setExclusiveLock(lock);
                fluidStorage.setFillGuard(() -> storage.amount() == 0L);
                storage.setFillGuard(fluidStorage::isEmpty);
            }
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
            return storage.canReceiveGas(side, gas);
        }

        @Override
        public boolean canDrawGas(EnumFacing side, Gas gas) {
            return storage.canDrawGas(side, gas);
        }

        @Override
        public int receiveGas(EnumFacing side, GasStack stack, boolean execute) {
            return storage.receiveGas(side, stack, execute);
        }

        @Override
        public GasStack drawGas(EnumFacing side, int amount, boolean execute) {
            return storage.drawGas(side, amount, execute);
        }
    }

    private static final class LaserCapability implements HatchBehavior {
        private LaserResourceType.Storage storage;

        @Override
        public LaserCapability newInstance() {
            return new LaserCapability();
        }

        @Override
        public void onAttach(HatchContext ctx) {
            List<LaserResourceType.Storage> list = new ArrayList<>(1);
            ctx.collectResourceHandlers(LASER, list);
            if (!list.isEmpty()) {
                storage = list.get(0);
            }
        }

        @Override
        public <T> T getCapability(HatchContext ctx, Capability<T> cap, EnumFacing side) {
            if (cap != null && cap == Capabilities.LASER_RECEPTOR_CAPABILITY && storage != null) {
                return Capabilities.LASER_RECEPTOR_CAPABILITY.cast(storage);
            }
            return null;
        }
    }
}
