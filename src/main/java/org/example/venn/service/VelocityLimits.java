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
    private final List<VelocityRule> velocityRules;

    public VelocityLimits(LimitProperties limitProperties) {
        int maxDailyCount = limitProperties.dailyCount();
        long maxDailyCents = limitProperties.dailyAmountCents();
        long maxWeeklyCents = limitProperties.weeklyAmountCents();
        this.velocityRules = List.of(
                new VelocityRule(DeclineReason.DAILY_COUNT_EXCEEDED,
                        (amountCents, currentUsage) -> currentUsage.dailyCount() >= maxDailyCount),
                new VelocityRule(DeclineReason.DAILY_AMOUNT_EXCEEDED,
                        (amountCents, currentUsage) ->
                                exceeds(maxDailyCents, currentUsage.dailyCents(), amountCents)),
                new VelocityRule(DeclineReason.WEEKLY_AMOUNT_EXCEEDED,
                        (amountCents, currentUsage) ->
                                exceeds(maxWeeklyCents, currentUsage.weeklyCents(), amountCents)));
    }

    /** Returns the first limit the load would break, or empty if the load is allowed. */
    public Optional<DeclineReason> check(long amountCents, Usage currentUsage) {
        return velocityRules.stream()
                .filter(rule -> rule.isBrokenBy(amountCents, currentUsage))
                .map(VelocityRule::reason)
                .findFirst();
    }

    private static boolean exceeds(long limitCents, long usedCents, long amountCents) {
        // Subtract instead of adding so that a huge amount cannot overflow.
        return amountCents > limitCents - usedCents;
    }
}
