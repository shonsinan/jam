package io.jam.ui;

import java.util.List;
import java.util.Map;

/**
 * Narrow view of a running Jam application consumed by UI components. Keeps UI modules independent
 * from the bootstrap module.
 */
public interface UiContext {

    String applicationName();

    List<UiComponentInfo> components();

    List<UiCapability> capabilities();

    /**
     * User-facing features declared by configuration, such as an opt-in web search toggle.
     */
    default List<UiFeature> features() {
        return List.of();
    }

    UiChatResult chat(String sessionId, String input);

    /**
     * Chat with the features the user activated for this turn. A feature may unlock tools that are
     * otherwise hidden from the model.
     */
    default UiChatResult chat(String sessionId, String input, List<String> activeFeatures) {
        return chat(sessionId, input);
    }

    /**
     * Chat with per-user memory isolation. When {@code userId} is non-blank, long-term memory is
     * scoped to that user.
     */
    default UiChatResult chat(String sessionId, String input, List<String> activeFeatures,
            String userId) {
        return chat(sessionId, input, activeFeatures);
    }

    /**
     * Chat with an interaction handler that allows the agent to interact with the user
     * mid-conversation (confirmations, choices, input).
     */
    default UiChatResult chat(String sessionId, String input, List<String> activeFeatures,
            String userId, InteractionHandler handler) {
        return chat(sessionId, input, activeFeatures, userId);
    }

    Object invokeAction(String capabilityId, String action, Map<String, Object> arguments);

    List<UiAudit> recentAudit(int limit);

    /**
     * Imports a document file into the knowledge base (parse → chunk → index).
     * Returns a human-readable result; unsupported/disabled knowledge base returns an
     * explanatory message instead of throwing.
     */
    default String importKnowledgeDocument(String path) {
        return "knowledge base not available";
    }

    /** Extensions supported by the knowledge parsers; empty when the knowledge base is off. */
    default List<String> knowledgeSupportedExtensions() {
        return List.of();
    }

    /** Number of knowledge chunks; -1 when the knowledge base is off. */
    default int knowledgeChunkCount() {
        return -1;
    }
}
