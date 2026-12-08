package io.jam.common.extension;

import io.jam.common.exception.JamException;

/**
 * Thrown when an extension cannot be loaded or invoked.
 */
public class ExtensionException extends JamException {

    public ExtensionException(String message) {
        super(message);
    }

    public ExtensionException(String message, Throwable cause) {
        super(message, cause);
    }
}
