package io.jam.logic.context;

import io.jam.llm.Message;
import io.jam.logic.intent.Intent;
import io.jam.memory.MemoryRecord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the prune pointer (chapter 04): trimmed memories must come with a recall path —
 * the pointer names the memory_search tool, so "pruned" means recallable, not lost.
 */
class DefaultContextManagerTest {

    @Test
    void trimmedMemoriesComeWithRecallPointer() {
        DefaultContextManager manager = new DefaultContextManager();
        List<MemoryRecord> memories = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            memories.add(new MemoryRecord("id-" + i, "s1", "user", "记忆 " + i,
                    System.currentTimeMillis(), Map.of()));
        }

        ManagedContext result = manager.prepare(new ContextRequest(
                Intent.UNKNOWN, "system prompt", memories, "当前输入", 10, ""));

        assertTrue(result.trimmed(), "30 memories with limit 10 should be trimmed");
        Message pointer = result.messages().stream()
                .filter(m -> m.content() != null && m.content().contains("已移出上下文"))
                .findFirst().orElse(null);
        assertNotNull(pointer, "should contain a prune pointer message");
        assertTrue(pointer.content().contains("memory_search"),
                "pointer should name the recall tool, got: " + pointer.content());
        assertTrue(pointer.content().contains("长期记忆存储"),
                "pointer should say where the content went, got: " + pointer.content());
    }

    @Test
    void untrimmedContextHasNoPointer() {
        DefaultContextManager manager = new DefaultContextManager();
        List<MemoryRecord> memories = List.of(
                new MemoryRecord("id-1", "s1", "user", "唯一记忆",
                        System.currentTimeMillis(), Map.of()));

        ManagedContext result = manager.prepare(new ContextRequest(
                Intent.UNKNOWN, "system prompt", memories, "当前输入", 24, ""));

        assertFalse(result.trimmed());
        boolean hasPointer = result.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("已移出上下文"));
        assertFalse(hasPointer, "no pointer when nothing was trimmed");
    }
}
