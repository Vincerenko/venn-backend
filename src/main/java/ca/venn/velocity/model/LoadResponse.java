package ca.venn.velocity.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record LoadResponse(
        String id,
        @JsonProperty("customer_id") String customerId,
        boolean accepted) {
}
