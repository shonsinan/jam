package io.jam.memory;

/**
 * Semantic fact kinds with their default importance and time to live.
 */
public enum FactKind {
    PREFERENCE(1, 90),
    DECISION(2, 180),
    CONSTRAINT(3, 365);

    private final int importance;
    private final int ttlDays;

    FactKind(int importance, int ttlDays) {
        this.importance = importance;
        this.ttlDays = ttlDays;
    }

    public int importance() {
        return importance;
    }

    public int ttlDays() {
        return ttlDays;
    }
}
