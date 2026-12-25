package org.example.venn.service;

import org.example.venn.config.LimitProperties;
import org.example.venn.model.DeclineReason;
import org.example.venn.model.Usage;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

@Component
public class VelocityLimits {
    /** Checked in this order. To add a limit, add a rule. */
    private final List<VelocityRule> rules;

    public VelocityLimits(LimitProperties limits) {
        int dailyCount = limits.dailyCount();
        long dailyCents = limits.dailyAmountCents();
        long weeklyCents = limits.weeklyAmountCents();
        this.rules = List.of(
                new VelocityRule(DeclineReason.DAILY_COUNT_EXCEEDED,
                        (amount, usage) -> usage.dailyCount() >= dailyCount),
                new VelocityRule(DeclineReason.DAILY_AMOUNT_EXCEEDED,
                        (amount, usage) -> exceeds(dailyCents, usage.dailyCents(), amount)),
                new VelocityRule(DeclineReason.WEEKLY_AMOUNT_EXCEEDED,
                        (amount, usage) -> exceeds(weeklyCents, usage.weeklyCents(), amount)));
    }

    /** Returns the first limit the load would break, or empty if the load is allowed. */
    public Optional<DeclineReason> check(long amountCents, Usage usage) {
        return rules.stream()
                .filter(rule -> rule.isBrokenBy(amountCents, usage))
                .map(VelocityRule::reason)
                .findFirst();
    }

    private static boolean exceeds(long limitCents, long usedCents, long amountCents) {
        // Subtract instead of adding so that a huge amount cannot overflow.
        return amountCents > limitCents - usedCents;
    }
}
