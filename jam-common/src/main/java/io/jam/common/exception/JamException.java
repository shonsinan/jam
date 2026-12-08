package io.jam.common.exception;

/**
 * Base runtime exception for the Jam framework.
 */
public class JamException extends RuntimeException {

    public JamException(String message) {
        super(message);
    }

    public JamException(String message, Throwable cause) {
        super(message, cause);
    }
}
