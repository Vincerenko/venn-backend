package ca.venn.velocity.service;

import ca.venn.velocity.model.LoadKey;
import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.ValidatedLoad;
import ca.venn.velocity.util.Money;
import ca.venn.velocity.util.UnicodeText;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

@Component
public class LoadValidator {
    private static final int MAX_ID_LENGTH = 255;
    private static final Pattern AMOUNT_FORMAT = Pattern.compile("\\$[0-9]+\\.[0-9]{2}");
    // Far outside real data, but well within what the database can store.
    private static final Instant MIN_TIME = Instant.parse("1900-01-01T00:00:00Z");
    private static final Instant MAX_TIME = Instant.parse("3000-01-01T00:00:00Z");

    /** Checks only the IDs, which is all that is needed to recognise a duplicate. */
    public LoadKey validateKey(LoadRequest loadRequest) {
        require(loadRequest != null, "Expected a JSON object");
        requireId(loadRequest.id(), "id");
        requireId(loadRequest.customerId(), "customer_id");
        return new LoadKey(loadRequest.customerId(), loadRequest.id());
    }

    public ValidatedLoad validate(LoadKey loadKey, LoadRequest loadRequest) {
        return new ValidatedLoad(loadKey, parseAmount(loadRequest.loadAmount()), parseTime(loadRequest.time()));
    }

    private static void requireId(String id, String fieldName) {
        require(id != null && !id.isBlank() && id.length() <= MAX_ID_LENGTH,
                fieldName + " must contain 1 to " + MAX_ID_LENGTH + " characters");
        // PostgreSQL cannot store NUL, line breaks would corrupt the logs, and an unpaired
        // surrogate would be saved as "?", so different IDs could become equal.
        require(id.chars().noneMatch(Character::isISOControl) && !UnicodeText.hasUnpairedSurrogate(id),
                fieldName + " must not contain control or broken characters");
    }

    private static long parseAmount(String loadAmount) {
        require(loadAmount != null && AMOUNT_FORMAT.matcher(loadAmount).matches(),
                "load_amount must have the form $123.45");
        long amountCents = amountToCents(loadAmount);
        require(amountCents > 0, "load_amount must be positive");
        return amountCents;
    }

    private static long amountToCents(String loadAmount) {
        try {
            return Money.toCents(new BigDecimal(loadAmount.substring(1)));
        } catch (ArithmeticException e) {
            throw new InvalidLoadException("load_amount is too large", e);
        }
    }

    private static Instant parseTime(String timestamp) {
        require(timestamp != null, "time is required");
        Instant attemptedAt = toInstant(timestamp);
        require(!attemptedAt.isBefore(MIN_TIME) && attemptedAt.isBefore(MAX_TIME), "time is out of range");
        return attemptedAt;
    }

    private static Instant toInstant(String timestamp) {
        try {
            return Instant.parse(timestamp);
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
