package org.example.venn.io;

import java.util.Map;

public record ProcessingSummary(long accepted, long declined, long duplicates, long invalid) {

    static ProcessingSummary of(Map<LineOutcome, Long> outcomeCounts) {
        return new ProcessingSummary(
                outcomeCounts.getOrDefault(LineOutcome.ACCEPTED, 0L),
                outcomeCounts.getOrDefault(LineOutcome.DECLINED, 0L),
                outcomeCounts.getOrDefault(LineOutcome.DUPLICATE, 0L),
                outcomeCounts.getOrDefault(LineOutcome.INVALID, 0L));
    }
}
