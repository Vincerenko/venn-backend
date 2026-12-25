package org.example.venn.service;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.ValidatedLoad;
import org.example.venn.util.Money;
import org.example.venn.util.UnicodeText;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Pattern;

@Component
public class LoadValidator {
    private static final int MAX_ID_LENGTH = 255;
    private static final Pattern MONEY = Pattern.compile("\\$[0-9]+\\.[0-9]{2}");
    // Far outside real data, but well within what the database can store.
    private static final Instant MIN_TIME = Instant.parse("1900-01-01T00:00:00Z");
    private static final Instant MAX_TIME = Instant.parse("3000-01-01T00:00:00Z");

    public ValidatedLoad validate(LoadRequest request) {
        validateIdentity(request);
        long amountCents = parseAmount(request.loadAmount());
        Instant time = parseTime(request.time());
        LocalDate day = time.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return new ValidatedLoad(request.id(), request.customerId(), amountCents, time, day, weekStart);
    }

    public void validateIdentity(LoadRequest request) {
        require(request != null, "Expected a JSON object");
        requireId(request.id(), "id");
        requireId(request.customerId(), "customer_id");
    }

    private static void requireId(String value, String field) {
        require(value != null && !value.isBlank() && value.length() <= MAX_ID_LENGTH,
                field + " must contain 1 to " + MAX_ID_LENGTH + " characters");
        // PostgreSQL cannot store NUL, line breaks would corrupt the logs, and an unpaired
        // surrogate would be saved as "?", so different IDs could become equal.
        require(value.chars().noneMatch(Character::isISOControl) && !UnicodeText.hasUnpairedSurrogate(value),
                field + " must not contain control or broken characters");
    }

    private static long parseAmount(String value) {
        require(value != null && MONEY.matcher(value).matches(), "load_amount must have the form $123.45");
        long cents = amountToCents(value);
        require(cents > 0, "load_amount must be positive");
        return cents;
    }

    private static long amountToCents(String value) {
        try {
            return Money.toCents(new BigDecimal(value.substring(1)));
        } catch (ArithmeticException e) {
            throw new InvalidLoadException("load_amount is too large", e);
        }
    }

    private static Instant parseTime(String value) {
        require(value != null, "time is required");
        Instant time = toInstant(value);
        require(!time.isBefore(MIN_TIME) && time.isBefore(MAX_TIME), "time is out of range");
        return time;
    }

    private static Instant toInstant(String value) {
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidLoadException("time must be an ISO 8601 timestamp", e);
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new InvalidLoadException(message);
        }
    }
}
