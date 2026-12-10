package io.jam.knowledge;

import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class KnowledgeToolProviderTest {

    @TempDir
    Path tempDir;

    @Test
    void searchToolReturnsHitsWithCitationIdsAndHints() {
        try (SqliteKnowledgeStore store = new SqliteKnowledgeStore(
                tempDir.resolve("kb.sqlite").toString())) {
            store.ingest("逆变器手册", "doc.md",
                    "直流过压保护阈值为 950V，超过即触发严重告警。散热风扇停转会引起母线电压波动。");

            Tool tool = new KnowledgeToolProvider(store).tools().get(0);
            assertEquals("knowledge_search", tool.descriptor().name());

            ToolResult result = tool.call(new ToolCall("knowledge_search",
                    Map.of("query", "直流过压保护阈值")), new ToolContext("s1", Map.of()));

            assertTrue(result.success());
            assertTrue(result.content().contains("共"), "should carry a hit-count hint");
            assertTrue(result.content().contains("相关度"), "should carry a top-score hint");
            assertTrue(result.content().contains("【c"), "hits should carry citation markers");
            assertTrue(result.content().contains("950V"));
        }
    }

    @Test
    void searchToolHandlesMissAndBlankQuery() {
        try (SqliteKnowledgeStore store = new SqliteKnowledgeStore(
                tempDir.resolve("kb.sqlite").toString())) {
            Tool tool = new KnowledgeToolProvider(store).tools().get(0);

            ToolResult miss = tool.call(new ToolCall("knowledge_search",
                    Map.of("query", "不存在的术语组合")), new ToolContext("s1", Map.of()));
            assertTrue(miss.success());
            assertTrue(miss.content().contains("未命中"), "miss should suggest a rewrite");

            ToolResult blank = tool.call(new ToolCall("knowledge_search",
                    Map.of()), new ToolContext("s1", Map.of()));
            assertFalse(blank.success(), "blank query should be an error");
        }
    }

    @Test
    void ingestToolParsesPathAndStoresDocument() throws Exception {
        Path file = tempDir.resolve("manual.md");
        Files.writeString(file, "直流过压保护阈值为 950V，超过即触发严重告警。");
        try (SqliteKnowledgeStore store = new SqliteKnowledgeStore(
                tempDir.resolve("kb.sqlite").toString())) {
            Tool tool = new KnowledgeToolProvider(store).tools().get(1);
            assertEquals("knowledge_ingest", tool.descriptor().name());
            assertEquals(ToolPermission.WRITE, tool.descriptor().permission());
            assertTrue(tool.descriptor().idempotent());
            assertTrue(tool.ui().requiresApproval());

            ToolResult result = tool.call(new ToolCall("knowledge_ingest",
                    Map.of("path", file.toString())), new ToolContext("s1", Map.of()));

            assertTrue(result.success());
            assertTrue(result.content().contains("已导入《manual》"));
            assertEquals(1, store.chunkCount());
            assertFalse(store.search("过压保护阈值", 1).isEmpty());
        }
    }

    @Test
    void toolsAreEmptyForNullStoreSafely() {
        Tool tool = new KnowledgeToolProvider(null).tools().get(0);
        ToolResult result = tool.call(new ToolCall("knowledge_search",
                Map.of("query", "x")), new ToolContext("s1", Map.of()));
        assertFalse(result.success());
    }
}
