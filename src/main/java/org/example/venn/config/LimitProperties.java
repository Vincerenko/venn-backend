package org.example.venn.config;

import org.example.venn.util.Money;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/** Velocity limits in dollars. Invalid values stop the application at startup. */
@ConfigurationProperties("app.limits")
public record LimitProperties(BigDecimal dailyAmount, BigDecimal weeklyAmount, int dailyCount) {

    public LimitProperties {
        toCents(dailyAmount, "daily-amount");
        toCents(weeklyAmount, "weekly-amount");
        if (dailyCount <= 0) {
            throw new IllegalArgumentException("app.limits.daily-count must be positive");
        }
    }

    public long dailyAmountCents() {
        return toCents(dailyAmount, "daily-amount");
    }

    public long weeklyAmountCents() {
        return toCents(weeklyAmount, "weekly-amount");
    }

    private static long toCents(BigDecimal dollars, String propertyName) {
        if (dollars == null || dollars.signum() <= 0) {
            throw new IllegalArgumentException("app.limits." + propertyName + " must be positive");
        }
        try {
            return Money.toCents(dollars);
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException(
                    "app.limits." + propertyName + " must be a valid amount in whole cents", e);
        }
    }
}
