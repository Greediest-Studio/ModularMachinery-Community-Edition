package com.shiver.mmceu.compat.ae2.bus;

import com.shiver.mmceu.compat.ae2.MENetworkTransferEndpoint;
import java.util.function.BiConsumer;
import javax.annotation.Nullable;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import thaumcraft.api.aspects.Aspect;

/**
 * Essentia-specialized ME network endpoint. Isolates Thaumic Energistics API types from the
 * bus behaviors while supporting snapshot enumeration and live SIMULATE/MODULATE transfers.
 */
public interface MEEssentiaEndpoint extends MENetworkTransferEndpoint {
    /**
     * Feeds all currently stored positive essentia amounts from the ME network into {@code sink}.
     */
    void readAvailableEssentia(BiConsumer<Aspect, Long> sink);

    /**
     * Extracts up to {@code amount} of {@code aspect} from the ME network.
     * Returns the exact extractable (when {@code simulate} is true) or extracted amount in {@code [0, amount]}.
     */
    long extractEssentia(Aspect aspect, long amount, boolean simulate);

    /**
     * Injects up to {@code amount} of {@code aspect} into the ME network.
     * Returns the exact acceptable (when {@code simulate} is true) or accepted amount in {@code [0, amount]}.
     */
    long injectEssentia(Aspect aspect, long amount, boolean simulate);

    /**
     * Identity token representing the backing ME essentia storage monitor so multiple buses
     * connected to the same network share a single deduplicated supply in ledgers and transactions.
     */
    default Object networkIdentity() {
        return this;
    }

    @Override
    default ItemStack pullItem(ItemStack request) {
        return ItemStack.EMPTY;
    }

    @Override
    default int pushItem(ItemStack offer) {
        return 0;
    }

    @Override
    @Nullable
    default FluidStack pullFluid(FluidStack request) {
        return null;
    }

    @Override
    default int pushFluid(FluidStack offer) {
        return 0;
    }
}
