package org.example.venn.service;

import org.example.venn.model.DeclineReason;
import org.example.venn.model.Usage;

/** One velocity limit: when it is broken, the load is declined for the given reason. */
record VelocityRule(DeclineReason reason, Condition brokenWhen) {

    @FunctionalInterface
    interface Condition {
        boolean test(long amountCents, Usage currentUsage);
    }

    boolean isBrokenBy(long amountCents, Usage currentUsage) {
        return brokenWhen.test(amountCents, currentUsage);
    }
}
