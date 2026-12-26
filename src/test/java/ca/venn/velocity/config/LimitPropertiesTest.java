package ca.venn.velocity.config;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LimitPropertiesTest {
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void weeklyLimitMayEqualTheDailyLimit() {
        assertThat(invalidProperties(new BigDecimal("5000"), new BigDecimal("5000.00"), 3)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            ",         20000,   3, dailyAmount",
            "0,        20000,   3, dailyAmount",
            "1.001,    20000,   3, dailyAmount",
            "5000.000, 20000,   3, dailyAmount",
            "5000,     ,        3, weeklyAmount",
            "5000,     -1,      3, weeklyAmount",
            "5000,     4999.99, 3, weeklyAmountAtLeastDailyAmount",
            "5000,     20000,   0, dailyCount"
    })
    void rejectsInvalidConfiguration(BigDecimal daily, BigDecimal weekly, int count, String property) {
        assertThat(invalidProperties(daily, weekly, count)).contains(property);
    }

    private static List<String> invalidProperties(BigDecimal daily, BigDecimal weekly, int count) {
        return VALIDATOR.validate(new LimitProperties(daily, weekly, count)).stream()
                .map(violation -> violation.getPropertyPath().toString())
                .toList();
    }
}
