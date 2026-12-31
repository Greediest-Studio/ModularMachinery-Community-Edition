package com.shiver.mmceu.client.jei;

import java.text.NumberFormat;
import net.minecraft.client.resources.I18n;

public final class JeiNumberFormat {
    private static final char[] SUFFIXES = {'K', 'M', 'G', 'T', 'P', 'E'};

    private JeiNumberFormat() {}

    public static String formatNumber(long value) {
        if (value < 1_000L) {
            return String.valueOf(value);
        }
        long div = 1L;
        int idx = 0;
        while (idx < SUFFIXES.length - 1 && value >= div * 1_000_000L) {
            div *= 1_000L;
            idx++;
        }
        return (value / div) / 1000.0 + String.valueOf(SUFFIXES[idx]);
    }

    public static String formatNumberToInt(long value) {
        if (value < 1_000L) {
            return String.valueOf(value);
        }
        long div = 1_000L;
        int idx = 0;
        while (idx < SUFFIXES.length - 1 && value >= div * 1_000L) {
            div *= 1_000L;
            idx++;
        }
        return (value / div) + String.valueOf(SUFFIXES[idx]);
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
}
