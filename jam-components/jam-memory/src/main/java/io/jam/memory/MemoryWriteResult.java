package io.jam.memory;

/**
 * Outcome of a layered memory write.
 */
public enum MemoryWriteResult {
    INSERTED,
    DUPLICATE,
    SUPERSEDED,
    REACTIVATED,
    REJECTED
}
