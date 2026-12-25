package org.example.venn.service;

import org.example.venn.model.Usage;
import org.springframework.stereotype.Component;

@Component
public class VelocityLimits {
    private static final long DAILY_CENTS = 500_000;
    private static final long WEEKLY_CENTS = 2_000_000;
    private static final long DAILY_COUNT = 3;

    public boolean allows(long amountCents, Usage usage) {
        return amountCents > 0
                && amountCents <= DAILY_CENTS - usage.dailyCents()
                && amountCents <= WEEKLY_CENTS - usage.weeklyCents()
                && usage.dailyCount() < DAILY_COUNT;
    }
}
