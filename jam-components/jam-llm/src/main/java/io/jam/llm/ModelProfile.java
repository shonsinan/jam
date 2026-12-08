package io.jam.llm;

import java.util.Set;

/**
 * A routable model: provider options plus the tags, context window and priority used to pick it.
 */
public record ModelProfile(String id, ModelOptions options, Set<String> tags,
        int contextWindow, int priority) {

    public ModelProfile {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("ModelProfile.id must not be blank");
        }
        if (options == null) {
            throw new IllegalArgumentException("ModelProfile.options must not be null");
        }
        tags = tags == null ? Set.of() : Set.copyOf(tags);
    }

    public boolean hasTag(String tag) {
        return tags.contains(tag);
    }

    /**
     * @return true when the profile can hold the estimated token count; unknown windows fit
     */
    public boolean fits(int estimatedTokens) {
        return contextWindow <= 0 || estimatedTokens <= contextWindow;
    }
}
