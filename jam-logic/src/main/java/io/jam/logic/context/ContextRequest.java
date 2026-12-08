package io.jam.logic.context;

import io.jam.logic.intent.Intent;
import io.jam.memory.MemoryRecord;

import java.util.Collections;
import java.util.List;

/**
 * Request for context management: system prompt, memory, current input and a size budget.
 */
public record ContextRequest(
        Intent intent,
        String systemPrompt,
        List<MemoryRecord> memories,
        String input,
        int maxMessages,
        String residentBlock) {

    public ContextRequest {
        intent = intent == null ? Intent.CHITCHAT : intent;
        memories = memories == null ? List.of() : List.copyOf(memories);
        residentBlock = residentBlock == null ? "" : residentBlock;
    }

    public ContextRequest(Intent intent, String systemPrompt, List<MemoryRecord> memories,
            String input, int maxMessages) {
        this(intent, systemPrompt, memories, input, maxMessages, "");
    }
}
