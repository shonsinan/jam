package io.jam.orchestrator.route;

import io.jam.llm.ChatModel;
import io.jam.llm.ModelOptions;

/**
 * Result of model routing: the chosen model plus the options it was created with.
 */
public record RoutedModel(String id, ChatModel model, ModelOptions options) {

    public RoutedModel {
        if (model == null) {
            throw new IllegalArgumentException("RoutedModel.model must not be null");
        }
    }
}
