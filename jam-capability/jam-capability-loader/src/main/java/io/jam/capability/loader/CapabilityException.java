package io.jam.capability.loader;

import io.jam.common.exception.JamException;

/**
 * Capability loading failure.
 */
public class CapabilityException extends JamException {

    public CapabilityException(String message) {
        super(message);
    }

    public CapabilityException(String message, Throwable cause) {
        super(message, cause);
    }
}
