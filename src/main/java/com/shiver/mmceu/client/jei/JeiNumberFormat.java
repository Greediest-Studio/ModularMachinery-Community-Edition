package com.shiver.mmceu.client.jei;

import com.shiver.mmceu.MMCEUMod;
import com.shiver.mmceu.hatch.resource.ItemRequirementStack;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import net.minecraft.client.resources.I18n;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntityFurnace;
import net.minecraft.util.NonNullList;
import net.minecraftforge.fml.common.registry.ForgeRegistries;

public final class JeiNumberFormat {
    private static volatile List<ItemStack> knownFuelStacks = null;
    private static volatile Future<Void> fuelInitFuture = null;

    private JeiNumberFormat() {}

    public static String formatNumber(long value) {
        if (value < 1_000L) {
            return String.valueOf(value);
        } else if (value < 1_000_000L) {
            return (double) Math.round((double) value) / 1000.0 + "K";
        } else if (value < 1_000_000_000L) {
            return (double) Math.round((double) (value / 1_000L)) / 1000.0 + "M";
        } else if (value < 1_000_000_000_000L) {
            return (double) Math.round((double) (value / 1_000_000L)) / 1000.0 + "G";
        } else if (value < 1_000_000_000_000_000L) {
            return (double) Math.round((double) (value / 1_000_000_000L)) / 1000.0 + "T";
        } else if (value < 1_000_000_000_000_000_000L) {
            return (double) Math.round((double) (value / 1_000_000_000_000L)) / 1000.0 + "P";
        } else {
            return (double) Math.round((double) (value / 1_000_000_000_000_000L)) / 1000.0 + "E";
        }
    }

    public static String formatNumberToInt(long value) {
        if (value < 1_000L) {
            return String.valueOf(value);
        } else if (value < 1_000_000L) {
            return value / 1_000 + "K";
        } else if (value < 1_000_000_000L) {
            return value / 1_000_000 + "M";
        } else if (value < 1_000_000_000_000L) {
            return value / 1_000_000_000L + "G";
        } else if (value < 1_000_000_000_000_000L) {
            return value / 1_000_000_000_000L + "T";
        } else if (value < 1_000_000_000_000_000_000L) {
            return value / 1_000_000_000_000_000L + "P";
        } else {
            return value / 1_000_000_000_000_000_000L + "E";
        }
    }

    public static String formatFloat(float value, int decimalFraction) {
        NumberFormat nf = NumberFormat.getNumberInstance();
        nf.setMaximumFractionDigits(decimalFraction);
        return nf.format(value);
    }

    public static String translate(String key, Object... args) {
        try {
            return I18n.format(key, args);
        } catch (NullPointerException | LinkageError headless) {
            return key;
        }
    }

    public static boolean hasKey(String key) {
        try {
            return I18n.hasKey(key);
        } catch (NullPointerException | LinkageError headless) {
            return false;
        }
    }

    public static boolean isModLoaded(String modId) {
        try {
            return net.minecraftforge.fml.common.Loader.isModLoaded(modId);
        } catch (RuntimeException | LinkageError headless) {
            return false;
        }
    }

    public static String formatIfTranslated(String key) {
        return hasKey(key) ? translate(key) : key;
    }

    public static synchronized void initializeFuels() {
        if (knownFuelStacks != null || fuelInitFuture != null) {
            return;
        }
        fuelInitFuture = CompletableFuture.runAsync(() -> {
            List<ItemStack> out = scanFuelItems();
            knownFuelStacks = Collections.unmodifiableList(out);
            fuelInitFuture = null;
        });
    }

    public static List<ItemStack> getFuelItems() {
        Future<Void> pending = fuelInitFuture;
        if (pending != null && !pending.isDone()) {
            try {
                pending.get();
            } catch (Throwable ignored) {
                return fallbackFuelItems();
            }
        }
        if (knownFuelStacks == null) {
            List<ItemStack> scanned = scanFuelItems();
            knownFuelStacks = Collections.unmodifiableList(scanned.isEmpty() ? fallbackFuelItems() : scanned);
        }
        return knownFuelStacks.isEmpty() ? fallbackFuelItems() : knownFuelStacks;
    }

    private static List<ItemStack> scanFuelItems() {
        List<ItemStack> out = new LinkedList<>();
        try {
            NonNullList<ItemStack> stacks = NonNullList.create();
            for (Item item : ForgeRegistries.ITEMS) {
                CreativeTabs tab = item.getCreativeTab();
                if (tab != null) {
                    try {
                        item.getSubItems(tab, stacks);
                    } catch (Throwable e) {
                        MMCEUMod.LOG.warn("Exception when loading fuel items for JEI", e);
                    }
                }
            }
            for (ItemStack stack : stacks) {
                try {
                    if (TileEntityFurnace.getItemBurnTime(stack) > 0) {
                        out.add(stack);
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static List<ItemStack> fallbackFuelItems() {
        List<ItemStack> list = new ArrayList<>();
        for (ItemStack item : new ItemStack[] {
            new ItemStack(Items.COAL),
            new ItemStack(Items.COAL, 1, 1),
            new ItemStack(Blocks.COAL_BLOCK),
            new ItemStack(Items.BLAZE_ROD),
            new ItemStack(Blocks.PLANKS)
        }) {
            if (ItemRequirementStack.burnTime(item) > 0) {
                list.add(item);
            }
        }
        return list;
    }
}
