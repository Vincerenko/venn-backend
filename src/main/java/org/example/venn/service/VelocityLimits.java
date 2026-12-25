package org.example.venn.service;

import org.example.venn.config.LimitProperties;
import org.example.venn.model.DeclineReason;
import org.example.venn.model.Usage;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class VelocityLimits {
    private final long dailyCents;
    private final long weeklyCents;
    private final int dailyCount;

    public VelocityLimits(LimitProperties properties) {
        this.dailyCents = properties.dailyAmountCents();
        this.weeklyCents = properties.weeklyAmountCents();
        this.dailyCount = properties.dailyCount();
    }

    /** Returns the first limit the load would break, or empty if the load is allowed. */
    public Optional<DeclineReason> check(long amountCents, Usage usage) {
        if (usage.dailyCount() >= dailyCount) {
            return Optional.of(DeclineReason.DAILY_COUNT_EXCEEDED);
        }
        // Subtract instead of adding so that a huge amount cannot overflow.
        if (amountCents > dailyCents - usage.dailyCents()) {
            return Optional.of(DeclineReason.DAILY_AMOUNT_EXCEEDED);
        }
        if (amountCents > weeklyCents - usage.weeklyCents()) {
            return Optional.of(DeclineReason.WEEKLY_AMOUNT_EXCEEDED);
        }
        return Optional.empty();
    }
}
