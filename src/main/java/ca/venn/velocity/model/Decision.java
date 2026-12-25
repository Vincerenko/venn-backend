package ca.venn.velocity.model;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/** The answer to a load. A declined load always has a reason, an accepted one never does. */
public record Decision(@Nullable DeclineReason declineReason) {
    private static final Decision ACCEPTED = new Decision(null);

    public static Decision accept() {
        return ACCEPTED;
    }

    public static Decision decline(DeclineReason reason) {
        return new Decision(Objects.requireNonNull(reason));
    }

    public boolean accepted() {
        return declineReason == null;
    }
}
