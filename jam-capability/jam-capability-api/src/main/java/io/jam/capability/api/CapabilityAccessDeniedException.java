package io.jam.capability.api;

import io.jam.common.exception.JamException;

/**
 * Thrown when a capability attempts to use a permission it did not declare.
 */
public class CapabilityAccessDeniedException extends JamException {

    public CapabilityAccessDeniedException(String message) {
        super(message);
    }
}
