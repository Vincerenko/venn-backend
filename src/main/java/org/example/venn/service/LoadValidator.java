package org.example.venn.service;

import org.example.venn.model.LoadRequest;
import org.example.venn.model.ValidatedLoad;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAdjusters;
import java.util.regex.Pattern;

@Component
public class LoadValidator {
    private static final Pattern MONEY = Pattern.compile("\\$[0-9]+\\.[0-9]{2}");

    public void validateIdentity(LoadRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Expected a JSON object");
        }
        requireId(request.id(), "id");
        requireId(request.customerId(), "customer_id");
    }

    public ValidatedLoad validate(LoadRequest request) {
        validateIdentity(request);
        if (request.loadAmount() == null || !MONEY.matcher(request.loadAmount()).matches()) {
            throw new IllegalArgumentException("load_amount must have the form $123.45");
        }

        long cents;
        try {
            cents = new BigDecimal(request.loadAmount().substring(1))
                    .movePointRight(2).longValueExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("load_amount is too large", e);
        }
        if (cents <= 0) {
            throw new IllegalArgumentException("load_amount must be positive");
        }

        Instant time;
        try {
            time = Instant.parse(request.time());
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("time must be an ISO 8601 timestamp", e);
        }
        LocalDate day = time.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return new ValidatedLoad(request.id(), request.customerId(), cents, time, day, weekStart);
    }

    private void requireId(String value, String field) {
        if (value == null || value.isBlank() || value.length() > 255) {
            throw new IllegalArgumentException(field + " must contain 1 to 255 characters");
        }
    }
}
