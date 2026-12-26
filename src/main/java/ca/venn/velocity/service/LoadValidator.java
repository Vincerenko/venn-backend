package ca.venn.velocity.service;

import ca.venn.velocity.config.LoadProperties;
import ca.venn.velocity.model.LoadKey;
import ca.venn.velocity.model.LoadRequest;
import ca.venn.velocity.model.ValidatedLoad;
import ca.venn.velocity.util.UnicodeText;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.regex.Pattern;

@Component
public class LoadValidator {
    private static final int MAX_ID_LENGTH = 64;
    // DECIMAL(19, 4) keeps this many digits before the decimal point.
    private static final int MAX_WHOLE_DIGITS = 15;
    private static final Pattern AMOUNT_FORMAT = Pattern.compile("\\$[0-9]+\\.[0-9]{2}");
    // Far outside real data, but well within what the database can store.
    private static final Instant MIN_TIME = Instant.parse("1900-01-01T00:00:00Z");
    private static final Instant MAX_TIME = Instant.parse("3000-01-01T00:00:00Z");

    private final Currency acceptedCurrency;

    public LoadValidator(LoadProperties loadProperties) {
        this.acceptedCurrency = loadProperties.currency();
    }

    /** Checks only the IDs, which is all that is needed to recognise a duplicate. */
    public LoadKey validateKey(LoadRequest loadRequest) {
        require(loadRequest != null, "Expected a JSON object");
        requireId(loadRequest.id(), "id");
        requireId(loadRequest.customerId(), "customer_id");
        return new LoadKey(loadRequest.customerId(), loadRequest.id());
    }

    public ValidatedLoad validate(LoadKey loadKey, LoadRequest loadRequest) {
        requireAcceptedCurrency(loadRequest.currency());
        return new ValidatedLoad(loadKey, parseAmount(loadRequest.loadAmount()), acceptedCurrency,
                parseTime(loadRequest.time()));
    }

    private static void requireId(String id, String fieldName) {
        require(id != null && !id.isBlank() && id.length() <= MAX_ID_LENGTH,
                fieldName + " must contain 1 to " + MAX_ID_LENGTH + " characters");
        // Line breaks would corrupt the logs, and an unpaired surrogate cannot be
        // written to the output as UTF-8.
        require(id.chars().noneMatch(Character::isISOControl) && !UnicodeText.hasUnpairedSurrogate(id),
                fieldName + " must not contain control or broken characters");
    }

    private void requireAcceptedCurrency(@Nullable String currency) {
        require(currency == null || currency.equals(acceptedCurrency.getCurrencyCode()),
                "currency must be " + acceptedCurrency.getCurrencyCode());
    }

    private static BigDecimal parseAmount(String loadAmount) {
        require(loadAmount != null && AMOUNT_FORMAT.matcher(loadAmount).matches(),
                "load_amount must have the form $123.45");
        BigDecimal amount = new BigDecimal(loadAmount.substring(1));
        require(amount.signum() > 0, "load_amount must be positive");
        require(amount.precision() - amount.scale() <= MAX_WHOLE_DIGITS, "load_amount is too large");
        return amount;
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
