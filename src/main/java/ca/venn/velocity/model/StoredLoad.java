package ca.venn.velocity.model;

/** A load that was already decided. */
public record StoredLoad(ValidatedLoad load, boolean accepted) {
}
