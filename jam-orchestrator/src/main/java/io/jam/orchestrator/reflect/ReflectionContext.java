package io.jam.orchestrator.reflect;

import io.jam.llm.ChatResponse;

/**
 * Input for reflection.
 */
public record ReflectionContext(String sessionId, ChatResponse lastResponse, int step, int maxSteps) {
}
