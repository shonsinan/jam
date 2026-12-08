package io.jam.memory;

/**
 * Memory destinations defined by the layered memory model.
 */
public enum MemoryLayer {
    /** Recent turns of the current conversation. */
    SESSION,
    /** Timestamped events with scope and source turns. */
    EPISODIC,
    /** Replaceable facts with a unique subject/attribute key. */
    SEMANTIC,
    /** Large raw material kept out of the prompt and fetched on demand. */
    ARCHIVE
}
