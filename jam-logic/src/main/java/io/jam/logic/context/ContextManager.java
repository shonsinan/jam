package io.jam.logic.context;

import io.jam.common.extension.SPI;

/**
 * Builds and trims the context window from system prompt, memory and current input.
 */
@SPI("default")
public interface ContextManager {

    ManagedContext prepare(ContextRequest request);
}
