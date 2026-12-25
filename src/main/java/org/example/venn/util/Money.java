package org.example.venn.util;

import java.math.BigDecimal;

public final class Money {
    private Money() {
    }

    /** Throws ArithmeticException if the amount has a fraction of a cent or does not fit in a long. */
    public static long toCents(BigDecimal dollars) {
        return dollars.movePointRight(2).longValueExact();
    }
}
