package com.shiver.mmceu.api.nbt;

import net.minecraft.nbt.NBTTagString;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Regex-capable NBT string tag matching case-insensitively against full string values,
 * preserving compiled {@link Pattern} across {@link #copy()}.
 */
public final class NBTPatternString extends NBTTagString {
    private final Pattern pattern;

    public NBTPatternString(String regex) {
        this(regex, Pattern.compile(Objects.requireNonNull(regex), Pattern.CASE_INSENSITIVE));
    }

    private NBTPatternString(String regex, Pattern pattern) {
        super(regex);
        this.pattern = pattern;
    }

    public boolean testString(String actual) {
        return actual != null && pattern.matcher(actual).matches();
    }

    @Override
    public NBTPatternString copy() {
        return new NBTPatternString(getString(), pattern);
    }
}
