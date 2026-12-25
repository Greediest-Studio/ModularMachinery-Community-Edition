package com.shiver.mmceu.compat.ae2;

import com.shiver.mmceu.api.hatch.HatchBehavior;
import com.shiver.mmceu.api.hatch.HatchGuiSchema;
import com.shiver.mmceu.api.hatch.HatchRole;
import com.shiver.mmceu.api.hatch.HatchSpec;
import com.shiver.mmceu.api.resource.ResourceType;
import com.shiver.mmceu.compat.mekanism.FlatGasStorage;
import com.shiver.mmceu.compat.mekanism.MekanismCompatPlugin;
import com.shiver.mmceu.hatch.BlockHatch;
import com.shiver.mmceu.hatch.HatchRegistry;
import mekanism.api.gas.GasStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Isolated helper loaded only when both AE2 and Mekanism are present, so {@link AE2CompatPlugin}
 * never carries bytecode references to Mekanism classes when Mekanism is absent.
 */
final class MEGasSupport {
    // TileHatch saves by behavior index. Keep the former gas capability's empty NBT position
    // so existing saves still load GasFilters and the input group at indices 3 and 4.
    private static final HatchBehavior RESERVED_GAS_SLOT = new HatchBehavior() {};
    private static final int PATTERN_GAS_SLOTS = 36;

    private MEGasSupport() {}

    static void addGasResource(HatchSpec.Builder builder) {
        builder.resource(MekanismCompatPlugin.GAS);
    }

    static void registerHatches(HatchRegistry hatches) {
        for (HatchRole role : new HatchRole[]{HatchRole.INPUT, HatchRole.OUTPUT}) {
            String suffix = role == HatchRole.INPUT ? "_input" : "_output";
            HatchSpec.Builder builder = HatchSpec.builder("me_gas" + suffix).role(role).resource(MekanismCompatPlugin.GAS)
                    .behavior(MEGridNodeBehavior::new)
                    .behavior(MekanismCompatPlugin.gasStorage(9, Integer.MAX_VALUE, false))
                    .behavior(RESERVED_GAS_SLOT)
                    .behavior(MEGasTransferBehavior::new)
                    .guiSchema(HatchGuiSchema.multiFluidTanks(9));
            if (role == HatchRole.INPUT) builder.behavior(com.shiver.mmceu.hatch.behavior.GroupInputBehavior::new);
            hatches.register(builder.build());
        }
    }

    static void registerTiles() {
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "me_gas_input"), MEHatchTile::new);
        BlockHatch.registerFactory(new ResourceLocation("mmceu", "me_gas_output"), MEHatchTile::new);
    }

    static PatternGasBuffer newPatternGasBuffer(Runnable listener) {
        return new MekanismPatternGasBuffer(listener);
    }

    private static final class MekanismPatternGasBuffer implements PatternGasBuffer {
        private final FlatGasStorage storage;

        MekanismPatternGasBuffer(Runnable listener) {
            this.storage = new FlatGasStorage(PATTERN_GAS_SLOTS, Integer.MAX_VALUE, false);
            this.storage.setChangeListener(listener);
        }

        @Override
        public boolean isEmpty() {
            for (int i = 0; i < storage.getTankCount(); i++) {
                if (storage.getTank(i) != null) return false;
            }
            return true;
        }

        @Override
        public boolean canAcceptAll(List<?> gases) {
            FlatGasStorage probe = storage.fork();
            for (Object obj : gases) {
                if (!(obj instanceof GasStack gas) || gas.getGas() == null || gas.amount <= 0) continue;
                if (probe.fill(gas.getGas(), gas.amount, true) != gas.amount) return false;
            }
            return true;
        }

        @Override
        public void acceptAll(List<?> gases) {
            FlatGasStorage next = storage.fork();
            for (Object obj : gases) {
                if (!(obj instanceof GasStack gas) || gas.getGas() == null || gas.amount <= 0) continue;
                if (next.fill(gas.getGas(), gas.amount, true) != gas.amount) {
                    throw new IllegalStateException("Gas buffer overflow after preflight");
                }
            }
            storage.swapContents(next);
        }

        @Override
        public boolean acceptOne(Object obj) {
            if (!(obj instanceof GasStack gas) || gas.getGas() == null || gas.amount <= 0) return false;
            return storage.fill(gas.getGas(), gas.amount, true) == gas.amount;
        }

        @Override
        public void flushTo(MENetworkTransferEndpoint endpoint) {
            for (int i = 0; i < storage.getTankCount(); i++) {
                GasStack stack = storage.getTank(i);
                if (stack == null || stack.getGas() == null || stack.amount <= 0) continue;
                int moved = endpoint.pushGas(stack.copy());
                if (moved < 0 || moved > stack.amount) throw new IllegalStateException("Invalid ME gas transfer amount");
                if (moved > 0) storage.drain(stack.getGas(), moved, true);
            }
        }

        @Override
        public <H> void collectIfGas(ResourceType<?, ?, H> type, List<H> out) {
            if (type == MekanismCompatPlugin.GAS) {
                out.add(type.handlerClass().cast(storage));
            }
        }

        @Override
        public void writeToNbt(NBTTagCompound tag) {
            if (!isEmpty()) storage.writeToNbt(tag);
        }

        @Override
        public void readFromNbt(NBTTagCompound tag) {
            storage.readFromNbt(tag);
        }

        @Override
        public void setChangeListener(@Nullable Runnable listener) {
            storage.setChangeListener(listener);
        }
    }
}
