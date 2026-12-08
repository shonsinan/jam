package io.jam.memory;

import io.jam.common.extension.SPI;

import java.util.List;

/**
 * Session memory storage extension point.
 */
@SPI("in-memory")
public interface MemoryStore {

    void append(MemoryRecord record);

    List<MemoryRecord> load(String sessionId, int limit);

    default List<MemoryRecord> load(String sessionId) {
        return load(sessionId, 50);
    }

    void clear(String sessionId);

    default List<MemoryRecord> search(String sessionId, String query, int limit) {
        return load(sessionId, limit);
    }

    default MemoryWriteResult writeFact(SemanticFact fact) {
        return MemoryWriteResult.REJECTED;
    }

    default MemoryWriteResult writeEpisode(Episode episode) {
        return MemoryWriteResult.REJECTED;
    }

    default List<SemanticFact> facts(String scope, int limit) {
        return List.of();
    }

    default List<Episode> episodes(String scope, int limit) {
        return List.of();
    }

    default List<SemanticFact> searchFacts(String scope, String query, int limit) {
        return List.of();
    }

    default MemoryWriteResult correct(String scope, String subject, String attribute, String value,
            String reason) {
        return MemoryWriteResult.REJECTED;
    }

    default int purgeSubject(String scope, String subject) {
        return 0;
    }

    default int sweepExpired(long now) {
        return 0;
    }

    default String renderResident(String scope, int budgetTokens) {
        return "";
    }
}
