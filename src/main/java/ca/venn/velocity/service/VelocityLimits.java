package ca.venn.velocity.service;

import ca.venn.velocity.config.LimitProperties;
import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.LimitCheckResult;
import ca.venn.velocity.model.database.Usage;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;
import java.util.function.BiPredicate;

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
                                wouldExceedLimit(maxDailyAmount, currentUsage.dailyAmount(), amount)),
                new VelocityRule(DeclineReason.WEEKLY_AMOUNT_EXCEEDED,
                        (amount, currentUsage) ->
                                wouldExceedLimit(maxWeeklyAmount, currentUsage.weeklyAmount(), amount)));
    }

    /** Declines the load with the first limit it would break, or accepts it. */
    public LimitCheckResult checkLimits(BigDecimal amount, Usage currentUsage) {
        return velocityRules.stream()
                .filter(rule -> rule.brokenWhen().test(amount, currentUsage))
                .map(VelocityRule::reason)
                .findFirst()
                .map(LimitCheckResult::decline)
                .orElseGet(LimitCheckResult::accept);
    }

    private static boolean wouldExceedLimit(BigDecimal limit, BigDecimal used, BigDecimal amount) {
        return used.add(amount).compareTo(limit) > 0;
    }

    /** One velocity limit: when it is broken, the load is declined for the given reason. */
    private record VelocityRule(DeclineReason reason, BiPredicate<BigDecimal, Usage> brokenWhen) {
    }
}
