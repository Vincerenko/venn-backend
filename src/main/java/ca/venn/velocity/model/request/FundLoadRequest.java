package ca.venn.velocity.model.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;

/** The task has no currency field. It is optional, so that a foreign amount is not read as dollars. */
public record FundLoadRequest(
        String id,
        @JsonProperty("customer_id") String customerId,
        @JsonProperty("load_amount") String loadAmount,
        String time,
        @Nullable String currency) {
}
