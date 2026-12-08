package io.jam.llm.mock;

import io.jam.llm.ChatModel;
import io.jam.llm.LlmProvider;
import io.jam.llm.ModelOptions;

/**
 * Offline provider used by the example application and tests.
 */
public class MockLlmProvider implements LlmProvider {

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public ChatModel create(ModelOptions options) {
        return new MockChatModel(options);
    }
}
