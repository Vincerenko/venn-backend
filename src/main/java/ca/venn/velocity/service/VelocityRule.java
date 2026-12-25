package ca.venn.velocity.service;

import ca.venn.velocity.model.DeclineReason;
import ca.venn.velocity.model.Usage;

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
