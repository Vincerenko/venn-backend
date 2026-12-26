package ca.venn.velocity.service;

import ca.venn.velocity.config.LimitProperties;
import ca.venn.velocity.model.Decision;
import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.Usage;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

@Component
public class VelocityLimits {
    /** Checked in this order. To add a limit, add a rule. */
    private final List<VelocityRule> velocityRules;

    public VelocityLimits(LimitProperties limitProperties) {
        int maxDailyCount = limitProperties.dailyCount();
        BigDecimal maxDailyAmount = limitProperties.dailyAmount();
        BigDecimal maxWeeklyAmount = limitProperties.weeklyAmount();
        this.velocityRules = List.of(
                new VelocityRule(DeclineReason.DAILY_COUNT_EXCEEDED,
                        (amount, currentUsage) -> currentUsage.dailyCount() >= maxDailyCount),
                new VelocityRule(DeclineReason.DAILY_AMOUNT_EXCEEDED,
                        (amount, currentUsage) ->
                                exceeds(maxDailyAmount, currentUsage.dailyAmount(), amount)),
                new VelocityRule(DeclineReason.WEEKLY_AMOUNT_EXCEEDED,
                        (amount, currentUsage) ->
                                exceeds(maxWeeklyAmount, currentUsage.weeklyAmount(), amount)));
    }

    /** Declines the load with the first limit it would break, or accepts it. */
    public Decision decide(BigDecimal amount, Usage currentUsage) {
        return velocityRules.stream()
                .filter(rule -> rule.isBrokenBy(amount, currentUsage))
                .map(VelocityRule::reason)
                .findFirst()
                .map(Decision::decline)
                .orElseGet(Decision::accept);
    }

    private static boolean exceeds(BigDecimal limit, BigDecimal used, BigDecimal amount) {
        return used.add(amount).compareTo(limit) > 0;
    }
}
