package io.jam.ui;

/**
 * Result of a chat turn rendered by a UI.
 */
public record UiChatResult(String sessionId, String content, int steps, String finishReason) {
}
