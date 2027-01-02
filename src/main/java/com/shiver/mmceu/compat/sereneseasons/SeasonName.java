package com.shiver.mmceu.compat.sereneseasons;

import java.util.Locale;

public enum SeasonName {
    SPRING,
    SUMMER,
    AUTUMN,
    WINTER;

    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static SeasonName parse(String raw) {
        if (raw == null) {
            throw invalid(null);
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            throw invalid(raw);
        }
        try {
            return SeasonName.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw invalid(raw);
        }
    }

    public static String normalize(String raw) {
        return parse(raw).key();
    }

    private static IllegalArgumentException invalid(String value) {
        return new IllegalArgumentException(
                "Unknown season '" + value + "'. Expected spring, summer, autumn, or winter.");
    }
}
