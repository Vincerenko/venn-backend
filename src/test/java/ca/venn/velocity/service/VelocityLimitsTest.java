package ca.venn.velocity.service;

import ca.venn.velocity.config.LimitProperties;
import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.Usage;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class VelocityLimitsTest {
    private final VelocityLimits velocityLimits = new VelocityLimits(
            new LimitProperties(new BigDecimal("5000"), new BigDecimal("20000"), 3));

    @ParameterizedTest(name = "{0} cents on top of {1}/{2}/{3} -> {4}")
    @CsvSource({
            // amount, daily cents, daily count, weekly cents, expected reason
            "500000,              0,      0, 0,       ",
            "500001,              0,      0, 0,       DAILY_AMOUNT_EXCEEDED",
            "1,                   499999, 1, 499999,  ",
            "1,                   500000, 1, 500000,  DAILY_AMOUNT_EXCEEDED",
            "100,                 200,    2, 200,     ",
            "100,                 300,    3, 300,     DAILY_COUNT_EXCEEDED",
            "500000,              0,      0, 1500000, ",
            "500000,              0,      0, 1500001, WEEKLY_AMOUNT_EXCEEDED",
            "9223372036854775807, 1,      1, 1,       DAILY_AMOUNT_EXCEEDED",
            // several limits broken at once: count, then daily, then weekly
            "500001,              500000, 3, 2000000, DAILY_COUNT_EXCEEDED",
            "500001,              0,      0, 2000000, DAILY_AMOUNT_EXCEEDED"
    })
    void reportsTheFirstBrokenLimit(long amount, long dailyCents, long dailyCount, long weeklyCents,
                                    DeclineReason expected) {
        assertThat(velocityLimits.decide(amount, new Usage(dailyCents, dailyCount, weeklyCents)).declineReason())
                .isEqualTo(expected);
    }
}
