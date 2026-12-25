package org.example.venn.model;

import java.time.Instant;
import java.time.LocalDate;

public record ValidatedLoad(
        String id,
        String customerId,
        long amountCents,
        Instant time,
        LocalDate day,
        LocalDate weekStart) {
}
