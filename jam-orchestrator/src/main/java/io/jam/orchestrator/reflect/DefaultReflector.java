package io.jam.orchestrator.reflect;

import io.jam.llm.ChatResponse;

/**
 * Default reflector: stop when the model produced a message without pending tool calls.
 */
public class DefaultReflector implements Reflector {

    @Override
    public Reflection decide(ReflectionContext context) {
        ChatResponse response = context.lastResponse();
        if (response == null) {
            return Reflection.continueLoop("no response");
        }
        if (response.hasToolCalls()) {
            return Reflection.continueLoop("tool calls pending");
        }
        return Reflection.done(response.content());
    }
}
