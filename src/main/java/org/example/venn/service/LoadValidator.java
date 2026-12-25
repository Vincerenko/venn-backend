package org.example.venn.service;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.ValidatedLoad;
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
    private static final Pattern MONEY = Pattern.compile("\\$[0-9]+\\.[0-9]{2}");
    // Far outside real data, but well within what the database can store.
    private static final Instant MIN_TIME = Instant.parse("1900-01-01T00:00:00Z");
    private static final Instant MAX_TIME = Instant.parse("3000-01-01T00:00:00Z");

    public void validateIdentity(LoadRequest request) {
        if (request == null) {
            throw new InvalidLoadException("Expected a JSON object");
        }
        requireId(request.id(), "id");
        requireId(request.customerId(), "customer_id");
    }

    public ValidatedLoad validate(LoadRequest request) {
        validateIdentity(request);
        if (request.loadAmount() == null || !MONEY.matcher(request.loadAmount()).matches()) {
            throw new InvalidLoadException("load_amount must have the form $123.45");
        }

        long cents;
        try {
            cents = new BigDecimal(request.loadAmount().substring(1))
                    .movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new InvalidLoadException("load_amount is too large", e);
        }
        if (cents <= 0) {
            throw new InvalidLoadException("load_amount must be positive");
        }

        if (request.time() == null) {
            throw new InvalidLoadException("time is required");
        }
        Instant time;
        try {
            time = Instant.parse(request.time());
        } catch (DateTimeParseException e) {
            throw new InvalidLoadException("time must be an ISO 8601 timestamp", e);
        }
        if (time.isBefore(MIN_TIME) || !time.isBefore(MAX_TIME)) {
            throw new InvalidLoadException("time is out of range");
        }
        LocalDate day = time.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return new ValidatedLoad(request.id(), request.customerId(), cents, time, day, weekStart);
    }

    private void requireId(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 255) {
            throw new InvalidLoadException(field + " must contain 1 to 255 characters");
        }
        // PostgreSQL cannot store NUL, line breaks would corrupt the logs, and an unpaired
        // surrogate would be saved as "?", so different IDs could become equal.
        if (value.codePoints().anyMatch(c -> Character.isISOControl(c)
                || Character.getType(c) == Character.SURROGATE)) {
            throw new InvalidLoadException(field + " must not contain control or broken characters");
        }
    }
}
