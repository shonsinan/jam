package io.jam.logic.execution;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Majority vote over normalized answers. Ties keep the earliest sample, which makes selection
 * deterministic for a fixed sampling order.
 */
public class VoteAnswerSelector implements AnswerSelector {

    @Override
    public String select(List<String> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return "";
        }
        Map<String, Integer> votes = new LinkedHashMap<>();
        Map<String, String> originals = new LinkedHashMap<>();
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            String key = normalize(candidate);
            votes.merge(key, 1, Integer::sum);
            originals.putIfAbsent(key, candidate);
        }
        if (votes.isEmpty()) {
            return "";
        }
        String best = votes.entrySet().stream()
                .max(Map.Entry.<String, Integer>comparingByValue()
                        .thenComparing(entry -> -indexOf(candidates, entry.getKey())))
                .map(Map.Entry::getKey)
                .orElse(candidates.get(0));
        return originals.get(best);
    }

    private int indexOf(List<String> candidates, String normalized) {
        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            if (candidate != null && normalize(candidate).equals(normalized)) {
                return i;
            }
        }
        return Integer.MAX_VALUE;
    }

    private String normalize(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
}
