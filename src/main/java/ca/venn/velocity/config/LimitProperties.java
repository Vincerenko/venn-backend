package ca.venn.velocity.config;

import ca.venn.velocity.util.Money;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/** Velocity limits in dollars. Invalid values stop the application at startup. */
@ConfigurationProperties("app.limits")
public record LimitProperties(BigDecimal dailyAmount, BigDecimal weeklyAmount, int dailyCount) {

    public LimitProperties {
        requireValidAmount(dailyAmount, "daily-amount");
        requireValidAmount(weeklyAmount, "weekly-amount");
        if (weeklyAmount.compareTo(dailyAmount) < 0) {
            throw new IllegalArgumentException(
                    "app.limits.weekly-amount must not be lower than app.limits.daily-amount");
        }
        if (dailyCount <= 0) {
            throw new IllegalArgumentException("app.limits.daily-count must be positive");
        }
    }

    public long dailyAmountCents() {
        return Money.toCents(dailyAmount);
    }

    public long weeklyAmountCents() {
        return Money.toCents(weeklyAmount);
    }

    private static void requireValidAmount(BigDecimal dollars, String propertyName) {
        if (dollars == null || dollars.signum() <= 0) {
            throw new IllegalArgumentException("app.limits." + propertyName + " must be positive");
        }
        if (!Money.isWholeCents(dollars)) {
            throw new IllegalArgumentException(
                    "app.limits." + propertyName + " must be a valid amount in whole cents");
        }
    }
}
