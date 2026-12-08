package io.jam.memory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Renders the resident memory block under a token budget. Facts are sorted by importance then
 * recency, events by recency; the footer always reports how many items were left out.
 */
public class ResidentBlockRenderer {

    public static final int DEFAULT_BUDGET = 600;
    private static final int FOOTER_RESERVE = 24;

    public String render(String scope, List<SemanticFact> facts, List<Episode> episodes, int budget) {
        int limit = budget <= 0 ? DEFAULT_BUDGET : budget;
        List<SemanticFact> residentFacts = facts.stream()
                .filter(SemanticFact::alwaysNeeded)
                .filter(SemanticFact::active)
                .filter(fact -> fact.confidence() >= 0.3)
                .sorted(Comparator.comparingInt(SemanticFact::importance).reversed()
                        .thenComparing(Comparator.comparingLong(SemanticFact::createdAt).reversed()))
                .toList();
        List<Episode> residentEpisodes = episodes.stream()
                .sorted(Comparator.comparingLong(Episode::occurredAt).reversed())
                .toList();

        String header = "<memory-block scope=\"" + (scope == null ? "default" : scope) + "\">";
        List<String> selected = new ArrayList<>();
        int used = estimateTokens(header) + estimateTokens("【常驻事实】") + FOOTER_RESERVE;
        int factCount = 0;
        for (SemanticFact fact : residentFacts) {
            String line = "- [" + fact.importance() + "] " + fact.subject() + " / "
                    + fact.attribute() + "：" + fact.value();
            int cost = estimateTokens(line);
            if (used + cost > limit) {
                break;
            }
            selected.add(line);
            used += cost;
            factCount++;
        }
        if (factCount > 0) {
            selected.add(0, "【常驻事实】");
        }
        int eventTitleIndex = selected.size();
        int eventCount = 0;
        boolean eventTitle = false;
        for (Episode episode : residentEpisodes) {
            String line = "- " + formatDate(episode.occurredAt()) + " " + episode.summary();
            int cost = estimateTokens(line);
            if (used + cost > limit) {
                break;
            }
            if (!eventTitle) {
                selected.add("【最近事件】");
                eventTitle = true;
            }
            selected.add(line);
            used += cost;
            eventCount++;
        }
        if (eventTitle) {
            eventTitleIndex = selected.size() - eventCount - 1;
        } else {
            eventTitleIndex = selected.size();
        }

        int omittedFacts = residentFacts.size() - factCount;
        int omittedEpisodes = residentEpisodes.size() - eventCount;
        StringBuilder footer = new StringBuilder();
        if (omittedFacts > 0 || omittedEpisodes > 0) {
            footer.append("另有 ").append(omittedFacts).append(" 条事实与 ")
                    .append(omittedEpisodes).append(" 条事件未常驻，需要时检索");
        }
        while (!selected.isEmpty() && used + estimateTokens(footer.toString()) > limit) {
            used -= estimateTokens(selected.remove(selected.size() - 1));
            if (selected.size() < eventTitleIndex + 1 && eventCount > 0) {
                break;
            }
        }
        StringBuilder block = new StringBuilder(header).append('\n');
        if (selected.isEmpty() && footer.length() == 0) {
            return "";
        }
        for (String line : selected) {
            block.append(line).append('\n');
        }
        if (footer.length() > 0) {
            block.append(footer).append('\n');
        }
        block.append("</memory-block>");
        return block.toString();
    }

    /** CJK characters count as one token, other characters as a quarter token. */
    public static int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        double tokens = 0;
        for (int i = 0; i < text.length(); i++) {
            tokens += isCjk(text.charAt(i)) ? 1 : 0.25;
        }
        return (int) Math.ceil(tokens);
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0x3040 && c <= 0x30FF) || (c >= 0xAC00 && c <= 0xD7AF);
    }

    private static String formatDate(long timestamp) {
        return java.time.Instant.ofEpochMilli(timestamp)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString();
    }
}
