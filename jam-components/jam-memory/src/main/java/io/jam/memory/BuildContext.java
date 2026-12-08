package io.jam.memory;

import java.util.List;

/**
 * Input for context assembly.
 */
public record BuildContext(
        String sessionId,
        String systemPrompt,
        String userInput,
        List<MemoryRecord> memories,
        String residentBlock) {

    public BuildContext {
        memories = memories == null ? List.of() : List.copyOf(memories);
        residentBlock = residentBlock == null ? "" : residentBlock;
    }

    public BuildContext(String sessionId, String systemPrompt, String userInput,
            List<MemoryRecord> memories) {
        this(sessionId, systemPrompt, userInput, memories, "");
    }
}
