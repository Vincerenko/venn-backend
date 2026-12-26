package ca.venn.velocity.model.response;

import com.fasterxml.jackson.annotation.JsonProperty;

public record FundLoadResponse(
        String id,
        @JsonProperty("customer_id") String customerId,
        boolean accepted) {
}
