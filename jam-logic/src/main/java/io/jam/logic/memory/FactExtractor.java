package io.jam.logic.memory;

import io.jam.common.extension.SPI;
import io.jam.memory.SemanticFact;

import java.util.List;

/**
 * Extracts long-term semantic facts from a completed conversation so the agent
 * accumulates knowledge across sessions without the model having to call
 * memory_write explicitly.
 */
@SPI("default")
public interface FactExtractor {

    /**
     * Scans the conversation and returns semantic facts worth persisting.
     *
     * @param sessionId   the session id
     * @param scope       the memory scope (may include user prefix)
     * @param userMessage the original user input
     * @param assistantReply the agent's final answer
     * @return list of semantic facts to write; empty if nothing worth remembering
     */
    List<SemanticFact> extract(String sessionId, String scope, String userMessage, String assistantReply);
}
