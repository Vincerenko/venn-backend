package ca.venn.velocity.service;

/** A known load ID was sent again with a different amount or time. */
public class ConflictingLoadException extends RuntimeException {
    public ConflictingLoadException() {
        super("This load ID was already used with a different amount or time");
    }
}
