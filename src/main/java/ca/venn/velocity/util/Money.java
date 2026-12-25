package ca.venn.velocity.util;

import java.math.BigDecimal;

public final class Money {
    private Money() {
    }

    /** Throws ArithmeticException if the amount has a fraction of a cent or does not fit in a long. */
    public static long toCents(BigDecimal dollars) {
        return dollars.movePointRight(2).longValueExact();
    }

    /** Whether {@link #toCents} can convert the amount exactly. */
    public static boolean isWholeCents(BigDecimal dollars) {
        try {
            toCents(dollars);
            return true;
        } catch (ArithmeticException e) {
            return false;
        }
    }
}
