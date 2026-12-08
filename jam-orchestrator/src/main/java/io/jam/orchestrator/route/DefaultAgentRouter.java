package io.jam.orchestrator.route;

import io.jam.llm.ChatModel;
import io.jam.llm.ModelProfile;

import java.util.Map;

/**
 * Default router: provider name, then model name, then the first registered model.
 */
public class DefaultAgentRouter implements AgentRouter {

    @Override
    public RoutedModel route(RoutingContext context) {
        if (context.models().isEmpty()) {
            return null;
        }
        String provider = context.options() == null ? null : context.options().provider();
        String modelName = context.options() == null ? null : context.options().model();
        String key = null;
        ChatModel selected = null;
        if (provider != null && context.models().containsKey(provider)) {
            key = provider;
            selected = context.models().get(provider);
        } else if (modelName != null && context.models().containsKey(modelName)) {
            key = modelName;
            selected = context.models().get(modelName);
        } else {
            Map.Entry<String, ChatModel> first = context.models().entrySet().iterator().next();
            key = first.getKey();
            selected = first.getValue();
        }
        ModelProfile profile = key == null ? null : context.profiles().get(key);
        return new RoutedModel(profile == null ? key : profile.id(), selected,
                profile == null ? context.options() : profile.options());
    }
}
