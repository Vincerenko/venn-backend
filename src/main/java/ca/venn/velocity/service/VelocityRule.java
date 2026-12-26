package ca.venn.velocity.service;

import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.Usage;

import java.math.BigDecimal;

/** One velocity limit: when it is broken, the load is declined for the given reason. */
record VelocityRule(DeclineReason reason, Condition brokenWhen) {

    @FunctionalInterface
    interface Condition {
        boolean test(BigDecimal amount, Usage currentUsage);
    }

    boolean isBrokenBy(BigDecimal amount, Usage currentUsage) {
        return brokenWhen.test(amount, currentUsage);
    }
}
