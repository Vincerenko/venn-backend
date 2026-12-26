package ca.venn.velocity.service.exceptions;

/** The load attempt itself is malformed. Retrying it cannot succeed. */
public class InvalidFundLoadException extends RuntimeException {
    public InvalidFundLoadException(String message) {
        super(message);
    }

    public InvalidFundLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
