package io.jam.orchestrator.reflect;

import io.jam.common.extension.SPI;

/**
 * Decides whether the agent loop is finished.
 */
@SPI("default")
public interface Reflector {

    Reflection decide(ReflectionContext context);
}
