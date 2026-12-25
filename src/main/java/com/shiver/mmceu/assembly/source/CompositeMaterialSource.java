package com.shiver.mmceu.assembly.source;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.items.ItemHandlerHelper;
import net.minecraftforge.items.wrapper.PlayerMainInvWrapper;

public final class CompositeMaterialSource implements MaterialSource {
    private final MaterialSource[] supply, recovery;

    public CompositeMaterialSource(MaterialSource... sources) {
        supply = sources.clone();
        recovery = sources.clone();
        Arrays.sort(supply, Comparator.comparingInt(MaterialSource::priority).reversed());
        Arrays.sort(
                recovery,
                Comparator.comparingInt(MaterialSource::recoveryPriority).reversed());
    }

    public static CompositeMaterialSource forPlayer(EntityPlayer player, MaterialSource... extra) {
        PlayerMainInvWrapper inventory = new PlayerMainInvWrapper(player.inventory);
        MaterialSource[] all = Arrays.copyOf(extra, extra.length + 3);
        all[extra.length] = new PlayerInventorySource(inventory);
        all[extra.length + 1] = new NestedContainerSource(inventory);
        all[extra.length + 2] = new FluidContainerSource(inventory);
        return new CompositeMaterialSource(all);
    }

    @Override
    public int priority() {
        return 0;
    }

    @Override
    public int extractItem(ItemStack item, int count, boolean simulate) {
        return transfer(item, null, count, false, simulate, null);
    }

    @Override
    public int extractFluid(FluidStack fluid, int amount, boolean simulate) {
        return transfer(ItemStack.EMPTY, fluid, amount, false, simulate, null);
    }

    @Override
    public int insertItem(ItemStack stack, boolean simulate) {
        return stack.getCount() - transfer(stack, null, stack.getCount(), true, simulate, null);
    }

    @Override
    public int insertFluid(FluidStack stack, boolean simulate) {
        return transfer(ItemStack.EMPTY, stack, stack.amount, true, simulate, null);
    }

    private static int move(
            MaterialSource source, ItemStack item, FluidStack fluid, int n, boolean insert, boolean simulate) {
        if (fluid != null) {
            return insert
                    ? source.insertFluid(new FluidStack(fluid, n), simulate)
                    : source.extractFluid(fluid, n, simulate);
        }
        return insert
                ? n - source.insertItem(ItemHandlerHelper.copyStackWithSize(item, n), simulate)
                : source.extractItem(item, n, simulate);
    }

    private int transfer(
            ItemStack item, FluidStack fluid, int amount, boolean insert, boolean simulate, int[] journal) {
        MaterialSource[] order = insert ? recovery : supply;
        int moved = 0;
        for (int i = 0; i < order.length && moved < amount; i++) {
            int n = move(order[i], item, fluid, amount - moved, insert, simulate);
            if (n < 0 || n > amount - moved) {
                throw new IllegalStateException("Invalid transfer amount " + n);
            }
            if (journal != null) {
                journal[i] = n;
            }
            moved += n;
        }
        return moved;
    }

    public int supplyExact(ItemStack item, FluidStack fluid, int amount, BooleanSupplier place) {
        return exchange(item, fluid, amount, place, null);
    }

    public int recoverExact(
            ItemStack item, FluidStack fluid, int amount, BooleanSupplier remove, BooleanSupplier restore) {
        return exchange(item, fluid, amount, remove, Objects.requireNonNull(restore));
    }

    private int exchange(ItemStack item, FluidStack fluid, int amount, BooleanSupplier edit, BooleanSupplier restore) {
        if (amount <= 0 || (fluid == null) == item.isEmpty()) {
            throw new IllegalArgumentException("Expected one material");
        }
        boolean insert = restore != null;
        int available = transfer(item, fluid, amount, insert, true, null);
        if (available < amount) {
            return amount - available;
        }
        int[] journal = new int[supply.length];
        if (insert && !edit.getAsBoolean()) {
            return -1;
        }
        boolean success = false;
        try {
            int actual = transfer(item, fluid, amount, insert, false, journal);
            if (actual < amount) {
                return amount - actual;
            }
            success = insert || edit.getAsBoolean();
            return success ? 0 : -1;
        } finally {
            if (!success) {
                MaterialSource[] order = insert ? recovery : supply;
                int left = 0;
                for (int i = order.length - 1; i >= 0; i--) {
                    int n = journal[i];
                    if (n > 0) {
                        left += n - move(order[i], item, fluid, n, !insert, false);
                    }
                }
                if (left > 0 && transfer(item, fluid, left, !insert, false, null) != left) {
                    throw new IllegalStateException("Material source refused compensation");
                }
                if (insert && !restore.getAsBoolean()) {
                    throw new IllegalStateException("Could not restore removed cell");
                }
            }
        }
    }
}
