package io.jam.knowledge;

import java.util.List;

/**
 * Knowledge base store: documents are ingested as searchable chunks; the agent retrieves
 * them on demand via the knowledge_search tool. Unlike memory (facts produced at runtime),
 * the knowledge base holds pre-ingested document corpora (write rarely, read often).
 */
public interface KnowledgeStore extends AutoCloseable {

    /**
     * Ingests a document: splits it into chunks and indexes them. Re-ingesting the same
     * source replaces its previous chunks (idempotent directory import).
     *
     * @return number of chunks created
     */
    int ingest(String title, String source, String text);

    /** Hybrid search: fused score of dense cosine and sparse keyword coverage. */
    List<KnowledgeHit> search(String query, int topK);

    /** Number of indexed chunks. */
    int chunkCount();

    /** Number of ingested documents. */
    int documentCount();

    /** Removes all chunks of a source. */
    int removeBySource(String source);

    void close();
}
