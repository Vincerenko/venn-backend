package ca.venn.velocity.service;

import ca.venn.velocity.config.LimitProperties;
import ca.venn.velocity.model.Decision;
import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.Usage;
import org.springframework.stereotype.Component;

import java.util.List;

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

    /** Declines the load with the first limit it would break, or accepts it. */
    public Decision decide(long amountCents, Usage currentUsage) {
        return velocityRules.stream()
                .filter(rule -> rule.isBrokenBy(amountCents, currentUsage))
                .map(VelocityRule::reason)
                .findFirst()
                .map(Decision::decline)
                .orElseGet(Decision::accept);
    }

    private static boolean exceeds(long limitCents, long usedCents, long amountCents) {
        // Subtract instead of adding so that a huge amount cannot overflow.
        return amountCents > limitCents - usedCents;
    }
}
