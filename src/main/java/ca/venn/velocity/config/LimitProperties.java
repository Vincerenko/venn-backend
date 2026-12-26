package ca.venn.velocity.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;

/** Velocity limits in the currency of the loads. Invalid values stop the application at startup. */
@Validated
@ConfigurationProperties("app.limits")
public record LimitProperties(
        @NotNull(message = REQUIRED) @Positive(message = POSITIVE)
        @Digits(integer = 15, fraction = 2, message = CENTS) BigDecimal dailyAmount,
        @NotNull(message = REQUIRED) @Positive(message = POSITIVE)
        @Digits(integer = 15, fraction = 2, message = CENTS) BigDecimal weeklyAmount,
        @Positive(message = POSITIVE) int dailyCount) {

    // Written out, because the built-in messages come in the language of the machine.
    private static final String REQUIRED = "is required";
    private static final String POSITIVE = "must be positive";
    private static final String CENTS = "must have at most 15 digits before the point and 2 after it";

    @AssertTrue(message = "weekly-amount must not be lower than daily-amount")
    public boolean isWeeklyAmountAtLeastDailyAmount() {
        return dailyAmount == null || weeklyAmount == null || weeklyAmount.compareTo(dailyAmount) >= 0;
    }
}
