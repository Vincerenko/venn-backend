package ca.venn.velocity.service;

import ca.venn.velocity.config.LimitProperties;
import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.database.Usage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class VelocityLimitsTest {
    private final VelocityLimits velocityLimits = new VelocityLimits(
            new LimitProperties(new BigDecimal("5000"), new BigDecimal("20000"), 3));

    @ParameterizedTest(name = "{0} on top of {1}/{2}/{3} -> {4}")
    @CsvSource({
            // amount, daily amount, daily count, weekly amount, expected reason
            "5000.00,            0,       0, 0,        ",
            "5000.01,            0,       0, 0,        DAILY_AMOUNT_EXCEEDED",
            "0.01,               4999.99, 1, 4999.99,  ",
            "0.01,               5000.00, 1, 5000.00,  DAILY_AMOUNT_EXCEEDED",
            "1.00,               2.00,    2, 2.00,     ",
            "1.00,               3.00,    3, 3.00,     DAILY_COUNT_EXCEEDED",
            "5000.00,            0,       0, 15000.00, ",
            "5000.00,            0,       0, 15000.01, WEEKLY_AMOUNT_EXCEEDED",
            "999999999999999.99, 0.01,    1, 0.01,     DAILY_AMOUNT_EXCEEDED",
            // several limits broken at once: count, then daily, then weekly
            "5000.01,            5000.00, 3, 20000.00, DAILY_COUNT_EXCEEDED",
            "5000.01,            0,       0, 20000.00, DAILY_AMOUNT_EXCEEDED"
    })
    void reportsTheFirstBrokenLimit(BigDecimal amount, BigDecimal dailyAmount, long dailyCount,
                                    BigDecimal weeklyAmount, DeclineReason expected) {
        Usage currentUsage = new Usage(dailyAmount, dailyCount, weeklyAmount);

        assertThat(velocityLimits.checkLimits(amount, currentUsage).declineReason()).isEqualTo(expected);
    }
}
