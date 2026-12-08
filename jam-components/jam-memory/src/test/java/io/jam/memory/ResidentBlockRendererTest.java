package io.jam.memory;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResidentBlockRendererTest {

    private final ResidentBlockRenderer renderer = new ResidentBlockRenderer();

    @Test
    void countsCjkAsOneTokenAndAsciiAsAQuarter() {
        assertEquals(2, ResidentBlockRenderer.estimateTokens("你好"));
        assertEquals(1, ResidentBlockRenderer.estimateTokens("abcd"));
        assertEquals(0, ResidentBlockRenderer.estimateTokens(""));
    }

    @Test
    void rendersFactsAndEventsUnderBudget() {
        List<SemanticFact> facts = List.of(
                SemanticFact.of("default", FactKind.CONSTRAINT, "user", "timezone", "Asia/Shanghai", true));
        List<Episode> episodes = List.of(
                Episode.of("default", "launched v1", System.currentTimeMillis(), List.of("t1")));

        String block = renderer.render("default", facts, episodes, 600);

        assertTrue(block.contains("<memory-block"));
        assertTrue(block.contains("timezone"));
        assertTrue(block.contains("launched v1"));
        assertTrue(block.contains("</memory-block>"));
    }

    @Test
    void reportsOmittedItemsInFooter() {
        List<SemanticFact> facts = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            facts.add(SemanticFact.of("default", FactKind.CONSTRAINT, "user", "attr" + i,
                    "value-with-a-lot-of-text-" + i, true));
        }

        String block = renderer.render("default", facts, List.of(), 60);

        assertTrue(block.contains("未常驻"), () -> "expected footer in: " + block);
    }

    @Test
    void skipsInactiveFacts() {
        SemanticFact active = SemanticFact.of("default", FactKind.PREFERENCE, "user", "a", "1", true);
        SemanticFact superseded = active.supersededBy("other");

        String block = renderer.render("default", List.of(active, superseded), List.of(), 600);

        assertEquals(1, countOccurrences(block, "user / a："));
    }

    private int countOccurrences(String text, String needle) {
        int count = 0;
        int index = text.indexOf(needle);
        while (index >= 0) {
            count++;
            index = text.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
