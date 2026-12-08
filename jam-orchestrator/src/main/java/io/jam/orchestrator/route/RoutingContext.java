package io.jam.orchestrator.route;

import io.jam.llm.ChatModel;
import io.jam.llm.ModelOptions;
import io.jam.llm.ModelProfile;

import java.util.Map;

/**
 * Input for model routing: the default model, all model profiles, and request signals used by auto
 * routing (intent, rough token estimate, long-context threshold).
 */
public record RoutingContext(
        String sessionId,
        ModelOptions options,
        Map<String, ChatModel> models,
        Map<String, ModelProfile> profiles,
        String input,
        String intent,
        int estimatedTokens,
        int longContextThreshold,
        String fallbackModel) {

    public RoutingContext {
        models = models == null ? Map.of() : Map.copyOf(models);
        profiles = profiles == null ? Map.of() : Map.copyOf(profiles);
        input = input == null ? "" : input;
        intent = intent == null ? "" : intent;
        estimatedTokens = Math.max(0, estimatedTokens);
        longContextThreshold = longContextThreshold <= 0 ? 4000 : longContextThreshold;
        fallbackModel = fallbackModel == null ? "" : fallbackModel;
    }

    public RoutingContext(String sessionId, ModelOptions options, Map<String, ChatModel> models) {
        this(sessionId, options, models, Map.of(), "", "", 0, 4000, "");
    }
}
