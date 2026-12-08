package io.jam.logic.intent;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Result of intent classification, including extracted entities used by rules and prompts.
 */
public record IntentResult(Intent intent, double confidence, String reason, Map<String, Object> entities) {

    public IntentResult {
        intent = intent == null ? Intent.UNKNOWN : intent;
        entities = entities == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(entities));
    }

    public static IntentResult of(Intent intent, double confidence, String reason) {
        return new IntentResult(intent, confidence, reason, Map.of());
    }
}
