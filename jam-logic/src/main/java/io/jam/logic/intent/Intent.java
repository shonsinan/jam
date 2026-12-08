package io.jam.logic.intent;

/**
 * High level intent detected from the user input. Drives strategy selection in the agent loop.
 */
public enum Intent {
    GREETING,
    QUESTION,
    TOOL_TASK,
    MEMORY_WRITE,
    MEMORY_QUERY,
    SUMMARY,
    CHITCHAT,
    UNKNOWN
}
