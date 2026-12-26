package ca.venn.velocity.io;

import java.util.Map;

public record ProcessingSummary(long accepted, long declined, long duplicates, long invalid) {

    static ProcessingSummary of(Map<InputLineOutcome, Long> outcomeCounts) {
        return new ProcessingSummary(
                outcomeCounts.getOrDefault(InputLineOutcome.ACCEPTED, 0L),
                outcomeCounts.getOrDefault(InputLineOutcome.DECLINED, 0L),
                outcomeCounts.getOrDefault(InputLineOutcome.DUPLICATE, 0L),
                outcomeCounts.getOrDefault(InputLineOutcome.INVALID, 0L));
    }
}
