package ca.venn.velocity.service;

import ca.venn.velocity.config.LoadProperties;
import ca.venn.velocity.model.LoadKey;
import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.ValidatedLoad;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Currency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadValidatorTest {
    private static final Currency CAD = Currency.getInstance("CAD");
    private static final String TIME = "2026-01-05T12:00:00Z";
    private final LoadValidator loadValidator = new LoadValidator(new LoadProperties(CAD));

    @ParameterizedTest
    @CsvSource({"$0.01, 0.01", "$123.45, 123.45", "$0005.00, 5.00",
            "$999999999999999.99, 999999999999999.99"})
    void readsTheAmount(String amount, BigDecimal expected) {
        assertThat(validate("1", "c", amount, TIME).amount()).isEqualTo(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "$", "123.45", "$123", "$1.5", "$1.001", "$-1.00", "-$1.00", "$1,000.00",
            "$1e3.00", " $1.00", "$1.00 ", "€1.00", "$٣.٠٠", "$0.00", "$1000000000000000.00"})
    void rejectsInvalidAmount(String amount) {
        assertInvalid("1", "c", amount, TIME, "load_amount");
    }

    @ParameterizedTest
    @CsvSource({
            "2026-01-05T00:00:00Z,      2026-01-05, 2026-01-05", // Monday starts its own week
            "2026-01-11T23:59:59Z,      2026-01-11, 2026-01-05", // Sunday still belongs to it
            "2026-01-12T00:00:00Z,      2026-01-12, 2026-01-12",
            "2026-01-01T01:00:00+02:00, 2025-12-31, 2025-12-29", // UTC day differs from the local one
            "2028-02-29T12:00:00Z,      2028-02-29, 2028-02-28"
    })
    void usesUtcDaysAndMondayWeeks(String time, LocalDate day, LocalDate weekStart) {
        ValidatedLoad load = validate("1", "c", "$1.00", time);

        assertThat(load.loadDay()).isEqualTo(day);
        assertThat(load.weekStart()).isEqualTo(weekStart);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "bad", "2026-01-05", "2026-01-05T12:00:00", "2026-02-30T12:00:00Z",
            "1899-12-31T23:59:59Z", "3000-01-01T00:00:00Z", "+999999999-01-01T00:00:00Z"})
    void rejectsInvalidTime(String time) {
        assertInvalid("1", "c", "$1.00", time, "time");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "  ", "a\nb", "a\u0000b", "\uD800", "a\uDC00b"})
    void rejectsInvalidIdentifiers(String value) {
        assertInvalid(value, "c", "$1.00", TIME, "id");
        assertInvalid("1", value, "$1.00", TIME, "customer_id");
    }

    @ParameterizedTest
    @ValueSource(strings = {"платёж", "\uD83D\uDE00", "'; DROP TABLE x; --", " 1 "})
    void keepsUnusualButValidIdentifiersUnchanged(String value) {
        assertThat(validate(value, value, "$1.00", TIME))
                .extracting(ValidatedLoad::key).isEqualTo(new LoadKey(value, value));
    }

    @Test
    void limitsIdentifierLength() {
        assertThat(validate("x".repeat(64), "c", "$1.00", TIME).key().loadId()).hasSize(64);
        assertInvalid("x".repeat(65), "c", "$1.00", TIME, "id");
    }

    @Test
    void acceptsALoadThatNamesTheConfiguredCurrency() {
        LoadRequest loadRequest = new LoadRequest("1", "c", "$1.00", TIME, "CAD");

        assertThat(loadValidator.validate(new LoadKey("c", "1"), loadRequest).currency()).isEqualTo(CAD);
    }

    @Test
    void acceptsOnlyTheConfiguredCurrency() {
        assertThat(validate("1", "c", "$1.00", TIME).currency()).isEqualTo(CAD);
        assertThatThrownBy(() -> loadValidator.validate(new LoadKey("c", "1"),
                new LoadRequest("1", "c", "$1.00", TIME, "USD")))
                .isInstanceOf(InvalidLoadException.class)
                .hasMessage("currency must be CAD");
    }

    @Test
    void rejectsMissingRequest() {
        assertThatThrownBy(() -> loadValidator.validateKey(null)).isInstanceOf(InvalidLoadException.class);
    }

    private ValidatedLoad validate(String id, String customer, String amount, String time) {
        LoadRequest loadRequest = new LoadRequest(id, customer, amount, time, null);
        return loadValidator.validate(loadValidator.validateKey(loadRequest), loadRequest);
    }

    private void assertInvalid(String id, String customer, String amount, String time, String field) {
        assertThatThrownBy(() -> validate(id, customer, amount, time))
                .isInstanceOf(InvalidLoadException.class)
                .hasMessageStartingWith(field + " ");
    }
}
