package org.example.venn.io;

import java.util.Map;

public record ProcessingSummary(long accepted, long declined, long duplicates, long invalid) {

    static ProcessingSummary of(Map<LineOutcome, Long> counts) {
        return new ProcessingSummary(
                counts.getOrDefault(LineOutcome.ACCEPTED, 0L),
                counts.getOrDefault(LineOutcome.DECLINED, 0L),
                counts.getOrDefault(LineOutcome.DUPLICATE, 0L),
                counts.getOrDefault(LineOutcome.INVALID, 0L));
    }
}
