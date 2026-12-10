package io.jam.agent;

import io.jam.common.extension.SPI;

import java.util.Map;

/**
 * Agent runtime entry point. The default implementation ({@code DefaultAgentRuntime}) is
 * configured by the assembler through setter methods on the concrete class. Alternative
 * implementations receive dependencies through {@link #configure(Map)} — the assembler calls
 * this with the same component map, so no cast to a specific class is needed.
 */
@SPI("default")
public interface AgentRuntime {

    AgentResponse chat(AgentSession session, AgentRequest request);

    /** The agent definition this runtime was configured with. */
    AgentDefinition getDefinition();

    /**
     * Injects all assembled components at once. The default implementation is a no-op;
     * {@code DefaultAgentRuntime} overrides it to delegate to its individual setters, keeping
     * the assembler free of casts.
     *
     * @param components a mutable map of component-role to instance; implementations may also
     *                   add their own sub-components for downstream use
     */
    default void configure(Map<String, Object> components) {
        // no-op: DefaultAgentRuntime overrides
    }

    default void destroy() {
    }
}
