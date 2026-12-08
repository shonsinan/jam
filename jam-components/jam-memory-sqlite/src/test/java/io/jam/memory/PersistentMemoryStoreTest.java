package io.jam.memory;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersistentMemoryStoreTest {

    private PersistentMemoryStore store;
    private Path dbPath;

    private PersistentMemoryStore createStore() throws Exception {
        dbPath = Files.createTempFile("jam-test-", ".sqlite");
        Files.deleteIfExists(dbPath);
        store = new PersistentMemoryStore(dbPath.toString());
        return store;
    }

    @AfterEach
    void tearDown() throws Exception {
        if (store != null) {
            store.close();
            store = null;
        }
        if (dbPath != null) {
            Files.deleteIfExists(dbPath);
        }
    }

    @Test
    void insertsThenDetectsDuplicate() throws Exception {
        PersistentMemoryStore s = createStore();
        SemanticFact fact = SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true);
        assertEquals(MemoryWriteResult.INSERTED, s.writeFact(fact));
        assertEquals(MemoryWriteResult.DUPLICATE, s.writeFact(fact));
    }

    @Test
    void supersedesAndKeepsChain() throws Exception {
        PersistentMemoryStore s = createStore();
        s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true));
        assertEquals(MemoryWriteResult.SUPERSEDED,
                s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "light", true)));
        List<SemanticFact> active = s.facts("default", 10);
        assertEquals(1, active.size());
        assertEquals("light", active.get(0).value());
    }

    @Test
    void reactivatesPreviousValue() throws Exception {
        PersistentMemoryStore s = createStore();
        s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true));
        s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "light", true));
        assertEquals(MemoryWriteResult.REACTIVATED,
                s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true)));
    }

    @Test
    void scopeIsolationPreventsCrossUserLeakage() throws Exception {
        PersistentMemoryStore s = createStore();
        s.writeFact(SemanticFact.of("user-alice", FactKind.PREFERENCE, "user", "theme", "dark", true));
        s.writeFact(SemanticFact.of("user-bob", FactKind.PREFERENCE, "user", "theme", "light", true));
        List<SemanticFact> aliceFacts = s.facts("user-alice", 10);
        List<SemanticFact> bobFacts = s.facts("user-bob", 10);
        assertEquals(1, aliceFacts.size());
        assertEquals("dark", aliceFacts.get(0).value());
        assertEquals(1, bobFacts.size());
        assertEquals("light", bobFacts.get(0).value());
        List<SemanticFact> aliceSearch = s.searchFacts("user-alice", "theme", 5);
        assertEquals(1, aliceSearch.size());
        assertFalse(aliceSearch.stream().anyMatch(f -> f.value().contains("light")));
    }

    @Test
    void searchFindsByKeyword() throws Exception {
        PersistentMemoryStore s = createStore();
        s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "timezone", "Asia/Shanghai", true));
        s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "editor", "vim", true));
        List<SemanticFact> hits = s.searchFacts("default", "timezone", 5);
        assertFalse(hits.isEmpty());
        assertEquals("timezone", hits.get(0).attribute());
    }

    @Test
    void sweepExpiresFactsPastTtl() throws Exception {
        PersistentMemoryStore s = createStore();
        long now = System.currentTimeMillis();
        SemanticFact expired = new SemanticFact("", "default", FactKind.PREFERENCE, "user", "old", "v",
                1, 0.8, 1, "test", now - 10_000, now - 1_000, "", FactStatus.ACTIVE, true);
        s.writeFact(expired);
        assertEquals(1, s.sweepExpired(now));
        assertTrue(s.facts("default", 10).isEmpty());
    }

    @Test
    void purgeRemovesFactsAndEpisodes() throws Exception {
        PersistentMemoryStore s = createStore();
        s.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true));
        s.writeEpisode(new Episode("", "default", "event", "talked about theme", "user",
                System.currentTimeMillis(), List.of("t1")));
        assertEquals(2, s.purgeSubject("default", "user"));
        assertTrue(s.facts("default", 10).isEmpty());
        assertTrue(s.episodes("default", 10).isEmpty());
    }

    @Test
    void persistsAcrossRestart() throws Exception {
        dbPath = Files.createTempFile("jam-test-restart-", ".sqlite");
        Files.deleteIfExists(dbPath);
        PersistentMemoryStore first = new PersistentMemoryStore(dbPath.toString());
        first.writeFact(SemanticFact.of("default", FactKind.CONSTRAINT, "user", "rule", "always do X", true));
        first.writeEpisode(Episode.of("default", "meeting", System.currentTimeMillis(), List.of("t1")));
        first.close();
        store = new PersistentMemoryStore(dbPath.toString());
        List<SemanticFact> facts = store.facts("default", 10);
        List<Episode> episodes = store.episodes("default", 10);
        assertEquals(1, facts.size());
        assertEquals("always do X", facts.get(0).value());
        assertEquals(1, episodes.size());
        assertEquals("meeting", episodes.get(0).summary());
        List<SemanticFact> hits = store.searchFacts("default", "rule", 5);
        assertFalse(hits.isEmpty());
    }

    @Test
    void residentBlockHonorsScope() throws Exception {
        PersistentMemoryStore s = createStore();
        s.writeFact(SemanticFact.of("user-alice", FactKind.PREFERENCE, "user", "theme", "dark", true));
        s.writeFact(SemanticFact.of("user-bob", FactKind.PREFERENCE, "user", "theme", "light", true));
        String aliceBlock = s.renderResident("user-alice", 600);
        String bobBlock = s.renderResident("user-bob", 600);
        assertTrue(aliceBlock.contains("dark"));
        assertFalse(aliceBlock.contains("light"));
        assertTrue(bobBlock.contains("light"));
        assertFalse(bobBlock.contains("dark"));
    }
}
