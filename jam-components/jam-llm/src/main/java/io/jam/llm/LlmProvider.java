package io.jam.llm;

import io.jam.common.extension.SPI;

/**
 * Creates chat models for a provider. Replaceable extension point.
 */
@SPI("openai")
public interface LlmProvider {

    String name();

    ChatModel create(ModelOptions options);
}
