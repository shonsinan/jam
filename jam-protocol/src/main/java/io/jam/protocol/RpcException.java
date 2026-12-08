package io.jam.protocol;

import io.jam.common.exception.JamException;

/**
 * Invocation level failure.
 */
public class RpcException extends JamException {

    public RpcException(String message) {
        super(message);
    }

    public RpcException(String message, Throwable cause) {
        super(message, cause);
    }
}
