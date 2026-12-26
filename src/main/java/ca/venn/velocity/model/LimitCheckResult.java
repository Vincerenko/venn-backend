package ca.venn.velocity.model;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** The result of checking a load against the limits. A declined load, and only that, has a reason. */
public record LimitCheckResult(Status status, @Nullable DeclineReason declineReason) {
    public enum Status { ACCEPTED, DECLINED }

    private static final LimitCheckResult ACCEPTED = new LimitCheckResult(Status.ACCEPTED, null);

    public LimitCheckResult {
        Objects.requireNonNull(status);
        if ((status == Status.DECLINED) != (declineReason != null)) {
            throw new IllegalArgumentException("A declined load, and only a declined one, has a reason");
        }
    }

    public static LimitCheckResult accept() {
        return ACCEPTED;
    }

    public static LimitCheckResult decline(DeclineReason reason) {
        return new LimitCheckResult(Status.DECLINED, reason);
    }

    public boolean accepted() {
        return status == Status.ACCEPTED;
    }
}
