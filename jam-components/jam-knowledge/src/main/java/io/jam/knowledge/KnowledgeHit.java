package io.jam.knowledge;

/**
 * One retrieval hit: the chunk identifier doubles as the citation marker in answers.
 *
 * @param chunkId unique chunk identifier (e.g. c0001)
 * @param docTitle title of the document the chunk belongs to
 * @param text chunk body
 * @param score fused retrieval score (dense cosine + sparse coverage), comparable only
 *              within a single search result list
 */
public record KnowledgeHit(String chunkId, String docTitle, String text, double score) {
}
