package org.example.venn.service;

/** The load attempt itself is malformed. Retrying it cannot succeed. */
public class InvalidLoadException extends RuntimeException {
    public InvalidLoadException(String message) {
        super(message);
    }

    public InvalidLoadException(String message, Throwable cause) {
        super(message, cause);
    }
}
