package io.jam.orchestrator.route;

import io.jam.llm.ChatModel;
import io.jam.llm.ModelProfile;
import io.jam.llm.ModelTags;

import java.util.Comparator;
import java.util.List;

/**
 * Automatic router: scores every configured profile by tags and request signals.
 *
 * <ul>
 *   <li>profiles whose context window cannot hold the estimated tokens are excluded</li>
 *   <li>tool tasks favor {@code reasoning}/{@code strong} and {@code tool-use}</li>
 *   <li>other turns favor {@code fast}/{@code cheap}</li>
 *   <li>long inputs favor {@code long-context}</li>
 *   <li>ties are broken by {@code priority}, then profile id</li>
 * </ul>
 *
 * Falls back to {@code routing.fallback} and then to the default model when no profile works.
 */
public class AutoAgentRouter implements AgentRouter {

    private static final int REASONING_BONUS = 30;
    private static final int TOOL_USE_BONUS = 20;
    private static final int FAST_BONUS = 20;
    private static final int CHEAP_BONUS = 10;
    private static final int MILD_REASONING_BONUS = 5;
    private static final int LONG_CONTEXT_BONUS = 25;
    private static final int DEFAULT_BONUS = 1;

    private final DefaultAgentRouter fallback = new DefaultAgentRouter();

    @Override
    public RoutedModel route(RoutingContext context) {
        if (context.profiles().isEmpty()) {
            return fallback.route(context);
        }
        List<ModelProfile> candidates = context.profiles().values().stream()
                .filter(profile -> profile.fits(context.estimatedTokens()))
                .toList();
        if (candidates.isEmpty()) {
            return fallbackModel(context).orElseGet(() -> fallback.route(context));
        }
        ModelProfile best = candidates.stream()
                .max(Comparator.comparingInt((ModelProfile profile) -> score(profile, context))
                        .thenComparingInt(ModelProfile::priority)
                        .thenComparing(ModelProfile::id))
                .orElse(null);
        if (best == null) {
            return fallback.route(context);
        }
        ChatModel model = context.models().get(best.id());
        if (model == null) {
            model = context.models().get(best.options().provider());
        }
        if (model == null) {
            model = context.models().get(best.options().model());
        }
        if (model == null) {
            return fallbackModel(context).orElseGet(() -> fallback.route(context));
        }
        return new RoutedModel(best.id(), model, best.options());
    }

    private java.util.Optional<RoutedModel> fallbackModel(RoutingContext context) {
        if (context.fallbackModel().isBlank()) {
            return java.util.Optional.empty();
        }
        ModelProfile profile = context.profiles().get(context.fallbackModel());
        if (profile == null) {
            return java.util.Optional.empty();
        }
        ChatModel model = context.models().get(profile.id());
        if (model == null) {
            model = context.models().get(profile.options().provider());
        }
        return model == null ? java.util.Optional.empty()
                : java.util.Optional.of(new RoutedModel(profile.id(), model, profile.options()));
    }

    private int score(ModelProfile profile, RoutingContext context) {
        int score = profile.priority();
        if (profile.hasTag(ModelTags.DEFAULT)) {
            score += DEFAULT_BONUS;
        }
        if ("TOOL_TASK".equals(context.intent())) {
            if (profile.hasTag(ModelTags.REASONING) || profile.hasTag(ModelTags.STRONG)) {
                score += REASONING_BONUS;
            }
            if (profile.hasTag(ModelTags.TOOL_USE)) {
                score += TOOL_USE_BONUS;
            }
        } else {
            if (profile.hasTag(ModelTags.FAST)) {
                score += FAST_BONUS;
            }
            if (profile.hasTag(ModelTags.CHEAP)) {
                score += CHEAP_BONUS;
            }
            if (profile.hasTag(ModelTags.REASONING)) {
                score += MILD_REASONING_BONUS;
            }
        }
        if (context.estimatedTokens() >= context.longContextThreshold()
                && profile.hasTag(ModelTags.LONG_CONTEXT)) {
            score += LONG_CONTEXT_BONUS;
        }
        return score;
    }
}
