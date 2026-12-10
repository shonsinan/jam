package io.jam.knowledge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SqliteKnowledgeStoreTest {

    @TempDir
    Path tempDir;

    private SqliteKnowledgeStore openStore() {
        return new SqliteKnowledgeStore(tempDir.resolve("kb.sqlite").toString());
    }

    @Test
    void ingestAndSearchHitsRelevantChunk() {
        try (SqliteKnowledgeStore store = openStore()) {
            store.ingest("逆变器手册", "doc-a.md",
                    "逆变器的直流过压保护阈值为 950V。超过阈值会触发严重告警并停机保护。\n\n"
                            + "散热风扇停转会导致机内温度升高，进而引起直流母线电压波动。");
            store.ingest("巡检流程", "doc-b.md",
                    "每日巡检应记录逆变器功率、温度与通信时延。每周五汇总一次巡检报告。");

            List<KnowledgeHit> hits = store.search("直流过压保护阈值是多少", 3);

            assertFalse(hits.isEmpty(), "should hit the inverter manual");
            assertEquals("逆变器手册", hits.get(0).docTitle());
            assertTrue(hits.get(0).text().contains("950V"));
            assertTrue(hits.get(0).chunkId().startsWith("c"), "chunk id should be a citation marker");
        }
    }

    @Test
    void reingestSameSourceReplacesChunks() {
        try (SqliteKnowledgeStore store = openStore()) {
            store.ingest("文档A", "a.md", "第一版内容：阈值 900V。");
            int firstCount = store.chunkCount();
            // Second version with a paragraph long enough (>500 chars) to form its own chunk
            store.ingest("文档A", "a.md", "第二版内容：阈值 950V。\n\n" + "风扇每季度清理一次。".repeat(60));

            assertEquals(1, store.documentCount(), "same source counts as one document");
            assertTrue(store.chunkCount() > firstCount,
                    "second version should produce more chunks than the single-chunk first version");
            List<KnowledgeHit> hits = store.search("阈值", 5);
            assertTrue(hits.stream().noneMatch(h -> h.text().contains("900V")),
                    "old version chunks must be replaced");
            assertTrue(hits.stream().anyMatch(h -> h.text().contains("950V")),
                    "new version chunks should be searchable");
        }
    }

    @Test
    void indexIsRebuiltAfterReopen() {
        String db = tempDir.resolve("kb-reopen.sqlite").toString();
        try (SqliteKnowledgeStore store = new SqliteKnowledgeStore(db)) {
            store.ingest("告警处置", "alarms.md", "严重告警应先确认设备状态，再通知运维值班人员。");
            assertTrue(store.chunkCount() > 0);
        }
        // Reopen — index rebuilt from SQLite
        try (SqliteKnowledgeStore reopened = new SqliteKnowledgeStore(db)) {
            assertTrue(reopened.chunkCount() > 0, "chunks should survive restart");
            List<KnowledgeHit> hits = reopened.search("严重告警处置流程", 3);
            assertFalse(hits.isEmpty(), "search should work after reopen");
        }
    }

    @Test
    void emptyQueryOrNoMatchReturnsEmpty() {
        try (SqliteKnowledgeStore store = openStore()) {
            store.ingest("文档", "d.md", "一些内容。");
            assertTrue(store.search("", 3).isEmpty());
            assertTrue(store.search("完全无关的词汇组合", 3).isEmpty());
        }
    }
}
