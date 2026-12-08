package io.jam.memory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryMemoryStoreTest {

    private final InMemoryMemoryStore store = new InMemoryMemoryStore();

    @Test
    void insertsThenDetectsDuplicate() {
        SemanticFact fact = SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true);

        assertEquals(MemoryWriteResult.INSERTED, store.writeFact(fact));
        assertEquals(MemoryWriteResult.DUPLICATE, store.writeFact(fact));
    }

    @Test
    void replacesValueAndKeepsSupersededChain() {
        SemanticFact first = SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true);
        SemanticFact second = SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "light", true);

        assertEquals(MemoryWriteResult.INSERTED, store.writeFact(first));
        assertEquals(MemoryWriteResult.SUPERSEDED, store.writeFact(second));

        List<SemanticFact> active = store.facts("default", 10);
        assertEquals(1, active.size());
        assertEquals("light", active.get(0).value());
    }

    @Test
    void reactivatesPreviousValue() {
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true));
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "light", true));

        SemanticFact back = SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true);
        assertEquals(MemoryWriteResult.REACTIVATED, store.writeFact(back));
    }

    @Test
    void rejectsBlankFact() {
        SemanticFact blank = new SemanticFact("", "default", FactKind.PREFERENCE, "user", "x", " ",
                0, 0, 0, "test", 1, 2, "", FactStatus.ACTIVE, true);

        assertEquals(MemoryWriteResult.REJECTED, store.writeFact(blank));
    }

    @Test
    void sweepExpiresFactsPastTtl() {
        long now = System.currentTimeMillis();
        SemanticFact expired = new SemanticFact("", "default", FactKind.PREFERENCE, "user", "old", "v",
                1, 0.8, 1, "test", now - 10_000, now - 1_000, "", FactStatus.ACTIVE, true);
        store.writeFact(expired);

        assertEquals(1, store.sweepExpired(now));
        assertTrue(store.facts("default", 10).isEmpty());
    }

    @Test
    void purgeRemovesFactsAndEpisodes() {
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true));
        store.writeEpisode(new Episode("", "default", "event", "talked about theme", "user",
                System.currentTimeMillis(), List.of("t1")));

        assertEquals(2, store.purgeSubject("default", "user"));
        assertTrue(store.facts("default", 10).isEmpty());
        assertTrue(store.episodes("default", 10).isEmpty());
    }

    @Test
    void searchesFactsByKeyword() {
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "timezone", "Asia/Shanghai", true));
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "editor", "vim", true));

        List<SemanticFact> hits = store.searchFacts("default", "timezone", 5);

        assertFalse(hits.isEmpty());
        assertEquals("timezone", hits.get(0).attribute());
    }

    @Test
    void residentBlockHonoursScopeAndAlwaysNeeded() {
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "theme", "dark", true));
        store.writeFact(SemanticFact.of("default", FactKind.PREFERENCE, "user", "tmp", "hidden", false));
        store.writeFact(SemanticFact.of("other", FactKind.PREFERENCE, "user", "lang", "java", true));

        String block = store.renderResident("default", 600);

        assertTrue(block.contains("theme"));
        assertFalse(block.contains("tmp"));
        assertFalse(block.contains("lang"));
    }
}
