package com.shiver.mmceu.recipe;

import java.util.function.Function;
import java.util.regex.Pattern;

/** Diagnostics may also contain arbitrary script messages, including literal percent signs. */
public final class DiagnosticText {
    private static final Pattern KEY = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_-]*(?:\\.[a-zA-Z0-9_/-]+)+");
    private DiagnosticText() {}

    public static boolean isKey(String value) {
        return value != null && KEY.matcher(value).matches();
    }

    public static String resolve(String value, Function<String, String> translate) {
        if (value == null || value.isEmpty()) return "";
        return isKey(value) ? translate.apply(value) : value;
    }
}
