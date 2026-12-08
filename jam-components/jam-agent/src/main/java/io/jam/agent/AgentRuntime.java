package io.jam.agent;

import io.jam.common.extension.SPI;

/**
 * Agent runtime entry point, maps to Dubbo's service layer.
 */
@SPI("default")
public interface AgentRuntime {

    AgentResponse chat(AgentSession session, AgentRequest request);

    default void destroy() {
    }
}
