package io.jam.logic.context;

import io.jam.knowledge.KnowledgeHit;
import io.jam.knowledge.KnowledgeStore;
import io.jam.llm.Message;
import io.jam.llm.Role;
import io.jam.logic.intent.Intent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Knowledge-aware context manager: pre-retrieves knowledge base hits before assembling context
 * so the model doesn't need to call {@code knowledge_search} explicitly for question/tool tasks.
 * Delegates base assembly to {@link DefaultContextManager} and injects a system message with the
 * retrieved fragments before the user input.
 */
public class KnowledgeAwareContextManager extends DefaultContextManager {

    private static final Logger LOG = LoggerFactory.getLogger(KnowledgeAwareContextManager.class);
    private static final int TOP_K = 3;

    private KnowledgeStore knowledgeStore;

    /** SPI configuration: extracts the knowledge store from the component map. */
    public void configure(Map<String, Object> components) {
        Object store = components.get("knowledgeStore");
        if (store instanceof KnowledgeStore ks) {
            this.knowledgeStore = ks;
        }
    }

    @Override
    public ManagedContext prepare(ContextRequest request) {
        ManagedContext base = super.prepare(request);
        if (knowledgeStore == null
                || (request.intent() != Intent.QUESTION && request.intent() != Intent.TOOL_TASK)
                || request.input() == null || request.input().isBlank()) {
            return base;
        }
        try {
            if (knowledgeStore.chunkCount() <= 0) {
                return base;
            }
            List<KnowledgeHit> hits = knowledgeStore.search(request.input(), TOP_K);
            if (hits == null || hits.isEmpty()) {
                return base;
            }
            Message knowledgeMessage = formatHits(hits);
            List<Message> messages = new ArrayList<>(base.messages());
            int insertAt = lastUserIndex(messages);
            if (insertAt < 0) {
                insertAt = messages.size();
            }
            messages.add(insertAt, knowledgeMessage);
            return new ManagedContext(messages, base.memoryUsed(), base.trimmed());
        } catch (Exception e) {
            LOG.warn("knowledge pre-retrieval failed, returning base context: {}", e.toString());
            return base;
        }
    }

    private Message formatHits(List<KnowledgeHit> hits) {
        StringBuilder sb = new StringBuilder("知识库相关片段：\n");
        for (KnowledgeHit hit : hits) {
            sb.append("【").append(hit.chunkId()).append("】(")
                    .append(hit.docTitle()).append(")\n")
                    .append(hit.text()).append('\n');
        }
        return Message.system(sb.toString());
    }

    private int lastUserIndex(List<Message> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).role() == Role.USER) {
                return i;
            }
        }
        return -1;
    }
}
