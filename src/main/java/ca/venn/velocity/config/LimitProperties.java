package ca.venn.velocity.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/** Velocity limits in the currency of the loads. Invalid values stop the application at startup. */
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

    private static void requireValidAmount(BigDecimal amount, String propertyName) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("app.limits." + propertyName + " must be positive");
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalArgumentException(
                    "app.limits." + propertyName + " must not have a fraction of a cent");
        }
    }
}
