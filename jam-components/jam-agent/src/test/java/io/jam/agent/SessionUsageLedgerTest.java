package io.jam.agent;

import io.jam.llm.Usage;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the per-session usage ledger (chapter 05): hit rate = cache_read /
 * (cache_read + cache_creation + fresh input); weighted cost = fresh×1.0 +
 * cache_read×0.1 + cache_creation×1.25.
 */
class SessionUsageLedgerTest {

    @Test
    void accumulatesAndComputesHitRate() {
        SessionUsageLedger ledger = new SessionUsageLedger();
        // Round 1: all fresh input (cache write), hit rate 0
        ledger.record(new Usage(1000, 50, 0, 1000));
        assertEquals(0.0, ledger.hitRate(), 0.0001);

        // Round 2: mostly cache reads
        ledger.record(new Usage(100, 60, 900, 0));

        Map<String, Object> snap = ledger.snapshot();
        assertEquals(2, snap.get("calls"));
        assertEquals(1100L, snap.get("promptTokens"));
        assertEquals(900L, snap.get("cacheReadTokens"));
        // hitRate = 900 / (900 + 1000 + 1100) = 0.3
        assertEquals(0.3, (double) snap.get("hitRate"), 0.0001);
        // weightedCost = 1100 + 900*0.1 + 1000*1.25 = 2440
        assertEquals(2440.0, (double) snap.get("weightedCost"), 0.01);
    }

    @Test
    void emptyLedgerHasZeroHitRate() {
        SessionUsageLedger ledger = new SessionUsageLedger();
        assertEquals(0.0, ledger.hitRate());
        assertEquals(0.0, ledger.weightedCost());
        ledger.record(null);
        assertEquals(0, ledger.snapshot().get("calls"));
    }

    @Test
    void perfectCachingApproachesHitRateOne() {
        SessionUsageLedger ledger = new SessionUsageLedger();
        for (int i = 0; i < 10; i++) {
            ledger.record(new Usage(0, 20, 2000, 0));
        }
        assertEquals(1.0, ledger.hitRate(), 0.0001,
                "all-cache-read input should give hit rate 1.0");
    }
}
