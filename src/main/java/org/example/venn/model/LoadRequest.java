package org.example.venn.model;

import com.fasterxml.jackson.annotation.JsonProperty;

public record LoadRequest(
        String id,
        @JsonProperty("customer_id") String customerId,
        @JsonProperty("load_amount") String loadAmount,
        String time) {
}
