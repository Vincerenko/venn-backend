package ca.venn.velocity.service;

import ca.venn.velocity.config.FundLoadProperties;
import ca.venn.velocity.model.request.FundLoadAttemptKey;
import ca.venn.velocity.model.request.FundLoadRequest;
import ca.venn.velocity.model.request.ValidatedFundLoadAttempt;
import ca.venn.velocity.service.exceptions.InvalidFundLoadException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FundLoadValidatorTest {
    private static final Currency CAD = Currency.getInstance("CAD");
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC);
    private static final String TIME = "2026-01-05T12:00:00Z";
    private final FundLoadValidator fundLoadValidator = new FundLoadValidator(new FundLoadProperties(CAD), NOW);

    @ParameterizedTest
    @CsvSource({"$0.01, 0.01", "$123.45, 123.45", "$0005.00, 5.00",
            "$999999999999999.99, 999999999999999.99"})
    void readsTheAmount(String amount, BigDecimal expected) {
        assertThat(validate("1", "2", amount, TIME).amount()).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "$", "123.45", "$123", "$1.5", "$1.001", "$-1.00", "-$1.00", "$1,000.00",
            "$1e3.00", " $1.00", "$1.00 ", "€1.00", "$٣.٠٠", "$0.00", "$1000000000000000.00",
            "$0000000000000001.00"})
    void rejectsInvalidAmount(String amount) {
        assertInvalid("1", "2", amount, TIME, "load_amount");
    }

    /** BigDecimal needs minutes for millions of digits, so the format check has to come first. */
    @Test
    @Timeout(10)
    void rejectsAHugeAmountQuickly() {
        assertInvalid("1", "2", "$" + "9".repeat(3_000_000) + ".00", TIME, "load_amount");
    }

    @ParameterizedTest
    @CsvSource({
            "2026-01-05T00:00:00Z,      2026-01-05, 2026-01-05", // Monday starts its own week
            "2026-01-11T23:59:59Z,      2026-01-11, 2026-01-05", // Sunday still belongs to it
            "2026-01-12T00:00:00Z,      2026-01-12, 2026-01-12",
            "2026-01-01T01:00:00+02:00, 2025-12-31, 2025-12-29", // UTC day differs from the local one
            "2024-02-29T12:00:00Z,      2024-02-29, 2024-02-26"
    })
    void usesUtcDaysAndMondayWeeks(String time, LocalDate day, LocalDate weekStart) {
        ValidatedFundLoadAttempt load = validate("1", "2", "$1.00", time);

        assertThat(load.loadDay()).isEqualTo(day);
        assertThat(load.weekStart()).isEqualTo(weekStart);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2000-01-01T00:00:00Z", "2026-06-01T00:00:00Z"})
    void acceptsTimesFrom2000UpToNow(String time) {
        assertThat(validate("1", "2", "$1.00", time).attemptedAt()).isEqualTo(Instant.parse(time));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "bad", "2026-01-05", "2026-01-05T12:00:00", "2026-02-30T12:00:00Z",
            "1999-12-31T23:59:59Z", "2026-06-01T00:00:01Z", "+999999999-01-01T00:00:00Z"})
    void rejectsInvalidTime(String time) {
        assertInvalid("1", "2", "$1.00", time, "time");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", " 1", "1 ", "abc", "-1", "1.5", "a\nb", "1\u0000", "\uD800", "١",
            "1'; DROP TABLE x; --"})
    void rejectsIdentifiersThatAreNotDigits(String value) {
        assertInvalid(value, "2", "$1.00", TIME, "id");
        assertInvalid("1", value, "$1.00", TIME, "customer_id");
    }

    @Test
    void keepsLeadingZeros() {
        assertThat(validate("007", "0", "$1.00", TIME).key()).isEqualTo(new FundLoadAttemptKey("0", "007"));
    }

    @Test
    void limitsIdentifierLength() {
        assertThat(validate("7".repeat(64), "2", "$1.00", TIME).key().loadId()).hasSize(64);
        assertInvalid("7".repeat(65), "2", "$1.00", TIME, "id");
    }

    @Test
    void acceptsALoadThatNamesTheConfiguredCurrency() {
        FundLoadRequest loadRequest = new FundLoadRequest("1", "2", "$1.00", TIME, "CAD");

        assertThat(fundLoadValidator.validate(new FundLoadAttemptKey("2", "1"), loadRequest).currency())
                .isEqualTo(CAD);
    }

    @Test
    void acceptsOnlyTheConfiguredCurrency() {
        assertThat(validate("1", "2", "$1.00", TIME).currency()).isEqualTo(CAD);
        assertThatThrownBy(() -> fundLoadValidator.validate(new FundLoadAttemptKey("2", "1"),
                new FundLoadRequest("1", "2", "$1.00", TIME, "USD")))
                .isInstanceOf(InvalidFundLoadException.class)
                .hasMessage("currency must be CAD");
    }

    @Test
    void rejectsMissingRequest() {
        assertThatThrownBy(() -> fundLoadValidator.validateKey(null)).isInstanceOf(InvalidFundLoadException.class);
    }

    private ValidatedFundLoadAttempt validate(String id, String customer, String amount, String time) {
        FundLoadRequest loadRequest = new FundLoadRequest(id, customer, amount, time, null);
        return fundLoadValidator.validate(fundLoadValidator.validateKey(loadRequest), loadRequest);
    }

    private void assertInvalid(String id, String customer, String amount, String time, String field) {
        assertThatThrownBy(() -> validate(id, customer, amount, time))
                .isInstanceOf(InvalidFundLoadException.class)
                .hasMessageStartingWith(field + " ");
    }
}
