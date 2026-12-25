package com.shiver.mmceu.api.nbt;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import javax.annotation.Nullable;
import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTPrimitive;
import net.minecraft.nbt.NBTTagByteArray;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagDouble;
import net.minecraft.nbt.NBTTagFloat;
import net.minecraft.nbt.NBTTagIntArray;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

public final class NbtMatcher {
    private static final int MAX_PATTERN_CACHE = 512;
    private static final ConcurrentHashMap<String, Pattern> PATTERN_CACHE = new ConcurrentHashMap<>();
    private static final Pattern INVALID_SENTINEL = Pattern.compile("(?!)");

    private NbtMatcher() {}

    public static boolean match(@Nullable NBTTagCompound expected, @Nullable NBTTagCompound actual) {
        if (expected == null) {
            return true;
        }
        if (actual == null) {
            return expected.getKeySet().isEmpty();
        }
        return matchCompound(expected, actual);
    }

    private static boolean matchCompound(NBTTagCompound expected, NBTTagCompound actual) {
        for (String key : expected.getKeySet()) {
            if (!actual.hasKey(key)) {
                return false;
            }
            if (!matchBase(expected.getTag(key), actual.getTag(key))) {
                return false;
            }
        }
        return true;
    }

    private static boolean matchBase(NBTBase expected, NBTBase actual) {
        if (expected instanceof NBTPatternString pattern) {
            return actual instanceof NBTTagString s && pattern.testString(s.getString());
        }
        if (expected instanceof NBTTagCompound expCompound) {
            return actual instanceof NBTTagCompound actCompound && matchCompound(expCompound, actCompound);
        }
        if (expected instanceof NBTTagList expList) {
            return actual instanceof NBTTagList actList && matchList(expList, actList);
        }
        if (expected instanceof NBTTagByteArray expBytes) {
            return actual instanceof NBTTagByteArray actBytes
                    && Arrays.equals(expBytes.getByteArray(), actBytes.getByteArray());
        }
        if (expected instanceof NBTTagIntArray expInts) {
            return actual instanceof NBTTagIntArray actInts
                    && Arrays.equals(expInts.getIntArray(), actInts.getIntArray());
        }
        if (expected instanceof NBTTagString expStr) {
            String expr = expStr.getString();
            if (actual instanceof NBTPrimitive actNum) {
                return matchNumericExpression(expr, actNum);
            }
            if (actual instanceof NBTTagString actStr) {
                return matchStringExpression(expr, actStr.getString());
            }
            return false;
        }
        if (expected instanceof NBTPrimitive expNum && actual instanceof NBTPrimitive actNum) {
            return comparePrimitives(expNum, actNum);
        }
        return expected.equals(actual);
    }

    private static boolean matchList(NBTTagList expected, NBTTagList actual) {
        int needed = expected.tagCount();
        if (needed == 0) {
            return true;
        }
        int have = actual.tagCount();
        if (have < needed) {
            return false;
        }
        List<NBTBase> pool = new ArrayList<>(have);
        for (int i = 0; i < have; i++) {
            pool.add(actual.get(i));
        }
        for (int i = 0; i < needed; i++) {
            NBTBase req = expected.get(i);
            boolean matched = false;
            for (int j = 0; j < pool.size(); j++) {
                if (matchBase(req, pool.get(j))) {
                    pool.remove(j);
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                return false;
            }
        }
        return true;
    }

    private static boolean comparePrimitives(NBTPrimitive expected, NBTPrimitive actual) {
        if (expected.equals(actual)) {
            return true;
        }
        if (expected instanceof NBTTagFloat
                || expected instanceof NBTTagDouble
                || actual instanceof NBTTagFloat
                || actual instanceof NBTTagDouble) {
            return Double.compare(expected.getDouble(), actual.getDouble()) == 0;
        }
        return expected.getLong() == actual.getLong();
    }

    public static boolean matchNumericExpression(String expr, NBTPrimitive actual) {
        if (expr == null) {
            return false;
        }
        String trimmed = expr.trim();
        int opLen;
        int op;
        if (trimmed.startsWith("<=")) {
            op = 1;
            opLen = 2;
        } else if (trimmed.startsWith(">=")) {
            op = 3;
            opLen = 2;
        } else if (trimmed.startsWith("==")) {
            op = 2;
            opLen = 2;
        } else if (trimmed.startsWith("<")) {
            op = 0;
            opLen = 1;
        } else if (trimmed.startsWith(">")) {
            op = 4;
            opLen = 1;
        } else {
            return false;
        }

        String numStr = trimmed.substring(opLen).trim();
        if (numStr.isEmpty()) {
            return false;
        }
        char last = numStr.charAt(numStr.length() - 1);
        boolean isFloatType = actual instanceof NBTTagFloat || actual instanceof NBTTagDouble;
        if (last == 'b' || last == 'B' || last == 's' || last == 'S' || last == 'l' || last == 'L') {
            numStr = numStr.substring(0, numStr.length() - 1).trim();
        } else if (last == 'f' || last == 'F' || last == 'd' || last == 'D') {
            numStr = numStr.substring(0, numStr.length() - 1).trim();
            isFloatType = true;
        }
        if (numStr.indexOf('.') >= 0 || numStr.indexOf('e') >= 0 || numStr.indexOf('E') >= 0) {
            isFloatType = true;
        }
        try {
            int cmp;
            if (isFloatType) {
                double threshold = Double.parseDouble(numStr);
                if (!Double.isFinite(threshold)) {
                    return false;
                }
                cmp = Double.compare(actual.getDouble(), threshold);
            } else {
                long threshold = Long.parseLong(numStr);
                cmp = Long.compare(actual.getLong(), threshold);
            }
            return switch (op) {
                case 0 -> cmp < 0;
                case 1 -> cmp <= 0;
                case 2 -> cmp == 0;
                case 3 -> cmp >= 0;
                case 4 -> cmp > 0;
                default -> false;
            };
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private static boolean matchStringExpression(String expr, String actual) {
        if (expr.equals(actual)) {
            return true;
        }
        String regex = expr;
        boolean explicit = false;
        if (regex.startsWith("regex:")) {
            regex = regex.substring("regex:".length());
            explicit = true;
        }
        if (!explicit && !hasRegexMetachar(regex)) {
            return false;
        }
        Pattern compiled = compileCached(regex);
        return compiled != null && compiled.matcher(actual).matches();
    }

    private static boolean hasRegexMetachar(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '^' || c == '$' || c == '*' || c == '+' || c == '?' || c == '[' || c == '(' || c == '|'
                    || c == '\\') {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static Pattern compileCached(String regex) {
        Pattern cached = PATTERN_CACHE.get(regex);
        if (cached != null) {
            return cached == INVALID_SENTINEL ? null : cached;
        }
        if (PATTERN_CACHE.size() >= MAX_PATTERN_CACHE) {
            PATTERN_CACHE.clear();
        }
        try {
            Pattern compiled = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
            PATTERN_CACHE.put(regex, compiled);
            return compiled;
        } catch (PatternSyntaxException ignored) {
            PATTERN_CACHE.put(regex, INVALID_SENTINEL);
            return null;
        }
    }
}
