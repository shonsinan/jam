package io.jam.llm.openai;

import io.jam.llm.ChatModel;
import io.jam.llm.LlmProvider;
import io.jam.llm.ModelOptions;

/**
 * OpenAI compatible provider.
 */
public class OpenAiLlmProvider implements LlmProvider {

    @Override
    public String name() {
        return "openai";
    }

    @Override
    public ChatModel create(ModelOptions options) {
        return new OpenAiChatModel(options);
    }
}
