package io.jam.agent;

import io.jam.llm.Usage;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Per-session usage ledger (chapter 05): accumulates the four normalized usage fields
 * across model calls and computes the cumulative cache hit rate and weighted cost,
 * so the value of prompt caching is accountable instead of assumed.
 */
public class SessionUsageLedger {

    private long promptTokens;
    private long completionTokens;
    private long cacheReadTokens;
    private long cacheCreationTokens;
    private int calls;

    public void record(Usage usage) {
        if (usage == null) {
            return;
        }
        calls++;
        promptTokens += usage.promptTokens();
        completionTokens += usage.completionTokens();
        cacheReadTokens += usage.cacheReadTokens();
        cacheCreationTokens += usage.cacheCreationTokens();
    }

    /** cache_read / (cache_read + cache_creation + fresh_input); 0.0 when no input yet. */
    public double hitRate() {
        long total = cacheReadTokens + cacheCreationTokens + promptTokens;
        return total == 0 ? 0.0 : cacheReadTokens / (double) total;
    }

    /** Weighted cost in token units: fresh×1.0 + cache_read×0.1 + cache_creation×1.25 (5m TTL tier). */
    public double weightedCost() {
        return promptTokens + cacheReadTokens * 0.1 + cacheCreationTokens * 1.25;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("calls", calls);
        map.put("promptTokens", promptTokens);
        map.put("completionTokens", completionTokens);
        map.put("cacheReadTokens", cacheReadTokens);
        map.put("cacheCreationTokens", cacheCreationTokens);
        map.put("hitRate", Math.round(hitRate() * 10000.0) / 10000.0);
        map.put("weightedCost", Math.round(weightedCost() * 100.0) / 100.0);
        return map;
    }
}
