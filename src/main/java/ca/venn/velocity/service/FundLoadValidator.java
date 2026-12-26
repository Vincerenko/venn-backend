package ca.venn.velocity.service;

import ca.venn.velocity.config.FundLoadProperties;
import ca.venn.velocity.model.request.FundLoadAttemptKey;
import ca.venn.velocity.model.request.FundLoadRequest;
import ca.venn.velocity.model.request.ValidatedFundLoadAttempt;
import ca.venn.velocity.service.exceptions.InvalidFundLoadException;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Currency;
import java.util.regex.Pattern;

@Component
public class FundLoadValidator {
    // All IDs in the provided input are digits. The database columns hold 64 characters.
    private static final Pattern ID_FORMAT = Pattern.compile("[0-9]{1,64}");
    // Up to 15 digits before the point, which is what DECIMAL(19, 4) holds. The bound also
    // keeps out huge numbers, which BigDecimal is slow to parse.
    private static final Pattern AMOUNT_FORMAT = Pattern.compile("\\$[0-9]{1,15}\\.[0-9]{2}");
    private static final Instant MIN_TIME = Instant.parse("2000-01-01T00:00:00Z");

    private final Currency acceptedCurrency;
    private final Clock clock;

    public FundLoadValidator(FundLoadProperties fundLoadProperties, Clock clock) {
        this.acceptedCurrency = fundLoadProperties.currency();
        this.clock = clock;
    }

    /** Checks only the IDs, which is all that is needed to recognise a duplicate. */
    public FundLoadAttemptKey validateKey(FundLoadRequest loadRequest) {
        require(loadRequest != null, "Expected a JSON object");
        requireId(loadRequest.id(), "id");
        requireId(loadRequest.customerId(), "customer_id");
        return new FundLoadAttemptKey(loadRequest.customerId(), loadRequest.id());
    }

    public ValidatedFundLoadAttempt validate(FundLoadAttemptKey loadKey, FundLoadRequest loadRequest) {
        requireAcceptedCurrency(loadRequest.currency());
        return new ValidatedFundLoadAttempt(loadKey, parseAmount(loadRequest.loadAmount()), acceptedCurrency,
                parseTime(loadRequest.time()));
    }

    private static void requireId(String id, String fieldName) {
        require(id != null && ID_FORMAT.matcher(id).matches(), fieldName + " must contain 1 to 64 digits");
    }

    private void requireAcceptedCurrency(@Nullable String currency) {
        require(currency == null || currency.equals(acceptedCurrency.getCurrencyCode()),
                "currency must be " + acceptedCurrency.getCurrencyCode());
    }

    private static BigDecimal parseAmount(String loadAmount) {
        require(loadAmount != null && AMOUNT_FORMAT.matcher(loadAmount).matches(),
                "load_amount has an invalid format");
        BigDecimal amount = new BigDecimal(loadAmount.substring(1));
        require(amount.compareTo(BigDecimal.ZERO) > 0, "load_amount must be positive");
        return amount;
    }

    private Instant parseTime(String timestamp) {
        require(timestamp != null, "time is required");
        Instant attemptedAt = toInstant(timestamp);
        require(!attemptedAt.isBefore(MIN_TIME) && !attemptedAt.isAfter(clock.instant()),
                "time is out of range");
        return attemptedAt;
    }

    private static Instant toInstant(String timestamp) {
        try {
            return Instant.parse(timestamp);
        } catch (DateTimeParseException e) {
            throw new InvalidFundLoadException("time must be an ISO 8601 timestamp", e);
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new InvalidFundLoadException(message);
        }
    }
}
