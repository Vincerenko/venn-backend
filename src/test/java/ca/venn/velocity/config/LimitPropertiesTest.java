package ca.venn.velocity.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimitPropertiesTest {

    @Test
    void convertsDollarsToCents() {
        var limitProperties = new LimitProperties(new BigDecimal("5000"), new BigDecimal("20000.50"), 3);

        assertThat(limitProperties.dailyAmountCents()).isEqualTo(500_000);
        assertThat(limitProperties.weeklyAmountCents()).isEqualTo(2_000_050);
    }

    @Test
    void weeklyLimitMayEqualTheDailyLimit() {
        var limitProperties = new LimitProperties(new BigDecimal("5000"), new BigDecimal("5000.00"), 3);

        assertThat(limitProperties.weeklyAmountCents()).isEqualTo(limitProperties.dailyAmountCents());
    }

    @ParameterizedTest
    @CsvSource({
            ",      20000, 3, daily-amount",
            "0,     20000, 3, daily-amount",
            "1.001, 20000, 3, daily-amount",
            "5000,  ,      3, weekly-amount",
            "5000,  -1,    3, weekly-amount",
            "5000,  4999.99, 3, weekly-amount",
            "5000,  20000, 0, daily-count"
    })
    void rejectsInvalidConfiguration(BigDecimal daily, BigDecimal weekly, int count, String property) {
        assertThatThrownBy(() -> new LimitProperties(daily, weekly, count))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(property);
    }
}
