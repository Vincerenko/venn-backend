package ca.venn.velocity.model.request;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Currency;

/** A well-formed load. Its day and week are derived, so they always match its time. */
public record ValidatedFundLoadAttempt(
        FundLoadAttemptKey key, BigDecimal amount, Currency currency, Instant attemptedAt) {

    public ValidatedFundLoadAttempt {
        // The database keeps microseconds. Truncate, because rounding could move a load into the next day.
        attemptedAt = attemptedAt.truncatedTo(ChronoUnit.MICROS);
    }

    public LocalDate loadDay() {
        return attemptedAt.atZone(ZoneOffset.UTC).toLocalDate();
    }

    public LocalDate weekStart() {
        return loadDay().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }
}
