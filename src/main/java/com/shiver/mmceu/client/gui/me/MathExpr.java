package com.shiver.mmceu.client.gui.me;

import java.math.BigInteger;

public final class MathExpr {
    static final int MAX_LENGTH = 96;
    private final String text;
    private int pos;

    private MathExpr(String text) {
        this.text = text;
    }

    public static int evaluate(String text, int fallback) {
        if (text != null && text.length() <= MAX_LENGTH) {
            MathExpr parser = new MathExpr(text);
            try {
                BigInteger value = parser.sum();
                if (parser.pos == text.length()) {
                    return value.max(BigInteger.ONE)
                            .min(BigInteger.valueOf(Integer.MAX_VALUE))
                            .intValue();
                }
            } catch (IllegalArgumentException | ArithmeticException invalid) {
            }
        }
        return Math.max(1, fallback);
    }

    private boolean take(char token) {
        while (pos < text.length() && Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
        if (pos >= text.length() || text.charAt(pos) != token) {
            return false;
        }
        pos++;
        return true;
    }

    private BigInteger sum() {
        BigInteger result = product();
        while (true) {
            if (take('+')) {
                result = result.add(product());
            } else if (take('-')) {
                result = result.subtract(product());
            } else {
                return result;
            }
        }
    }

    private BigInteger product() {
        BigInteger result = factor();
        while (true) {
            if (take('*')) {
                result = result.multiply(factor());
            } else if (take('/')) {
                result = result.divide(factor());
            } else {
                return result;
            }
        }
    }

    private BigInteger factor() {
        if (take('-')) {
            return factor().negate();
        }
        if (take('+')) {
            return factor();
        }
        if (take('(')) {
            BigInteger inner = sum();
            if (!take(')')) {
                throw new IllegalArgumentException();
            }
            return inner;
        }
        int start = pos;
        while (pos < text.length() && text.charAt(pos) >= '0' && text.charAt(pos) <= '9') {
            pos++;
        }
        if (pos == start) {
            throw new IllegalArgumentException();
        }
        return new BigInteger(text.substring(start, pos));
    }
}
