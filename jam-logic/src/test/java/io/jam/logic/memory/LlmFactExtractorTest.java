package io.jam.logic.memory;

import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.ModelOptions;
import io.jam.memory.FactKind;
import io.jam.memory.SemanticFact;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the {@link LlmFactExtractor} SPI implementation: JSON parsing, code-fence
 * stripping, error resilience, and blank-field filtering.
 */
class LlmFactExtractorTest {

    @Test
    void noChatModelReturnsEmptyList() {
        LlmFactExtractor extractor = new LlmFactExtractor();
        // No configure() call — chatModel is null
        List<SemanticFact> facts = extractor.extract("s1", "default", "hello", "hi there");
        assertNotNull(facts);
        assertTrue(facts.isEmpty());
    }

    @Test
    void validJsonResponseProducesFacts() {
        String json = "[{\"kind\":\"PREFERENCE\",\"subject\":\"user\",\"attribute\":\"language\","
                + "\"value\":\"Chinese\",\"alwaysNeeded\":false},"
                + "{\"kind\":\"DECISION\",\"subject\":\"project\",\"attribute\":\"framework\","
                + "\"value\":\"jam\",\"alwaysNeeded\":true}]";
        LlmFactExtractor extractor = newExtractor(new StubChatModel(json));

        List<SemanticFact> facts = extractor.extract("s1", "default",
                "I prefer Chinese", "Got it");

        assertEquals(2, facts.size());
        SemanticFact first = facts.get(0);
        assertEquals(FactKind.PREFERENCE, first.kind());
        assertEquals("user", first.subject());
        assertEquals("language", first.attribute());
        assertEquals("Chinese", first.value());
        assertFalse(first.alwaysNeeded());

        SemanticFact second = facts.get(1);
        assertEquals(FactKind.DECISION, second.kind());
        assertTrue(second.alwaysNeeded());
    }

    @Test
    void codeFencedJsonIsParsed() {
        String fenced = "```json\n[{\"kind\":\"CONSTRAINT\",\"subject\":\"system\","
                + "\"attribute\":\"timeout\",\"value\":\"30s\",\"alwaysNeeded\":true}]\n```";
        LlmFactExtractor extractor = newExtractor(new StubChatModel(fenced));

        List<SemanticFact> facts = extractor.extract("s1", "default", "set timeout", "ok");

        assertEquals(1, facts.size());
        assertEquals(FactKind.CONSTRAINT, facts.get(0).kind());
    }

    @Test
    void invalidJsonReturnsEmptyList() {
        LlmFactExtractor extractor = newExtractor(new StubChatModel("This is not JSON"));

        List<SemanticFact> facts = extractor.extract("s1", "default", "hello", "hi");

        assertNotNull(facts);
        assertTrue(facts.isEmpty());
    }

    @Test
    void emptyArrayReturnsEmptyList() {
        LlmFactExtractor extractor = newExtractor(new StubChatModel("[]"));

        List<SemanticFact> facts = extractor.extract("s1", "default", "hello", "hi");

        assertNotNull(facts);
        assertTrue(facts.isEmpty());
    }

    @Test
    void llmCallFailureReturnsEmptyList() {
        LlmFactExtractor extractor = newExtractor(
                new StubChatModel(new RuntimeException("model unavailable")));

        List<SemanticFact> facts = extractor.extract("s1", "default", "hello", "hi");

        assertNotNull(facts);
        assertTrue(facts.isEmpty());
    }

    @Test
    void factsWithBlankAttributeAreSkipped() {
        String json = "[{\"kind\":\"PREFERENCE\",\"subject\":\"user\",\"attribute\":\"\","
                + "\"value\":\"x\"},"
                + "{\"kind\":\"PREFERENCE\",\"subject\":\"user\",\"attribute\":\"lang\","
                + "\"value\":\"en\"}]";
        LlmFactExtractor extractor = newExtractor(new StubChatModel(json));

        List<SemanticFact> facts = extractor.extract("s1", "default", "hello", "hi");

        assertEquals(1, facts.size());
        assertEquals("lang", facts.get(0).attribute());
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static LlmFactExtractor newExtractor(ChatModel model) {
        LlmFactExtractor extractor = new LlmFactExtractor();
        extractor.configure(Map.of(
                "chatModel", model,
                "modelOptions", ModelOptions.mock()));
        return extractor;
    }

    /** A stub ChatModel that returns a fixed response or throws a fixed exception. */
    private static class StubChatModel implements ChatModel {
        private final String response;
        private final RuntimeException exception;

        StubChatModel(String response) {
            this.response = response;
            this.exception = null;
        }

        StubChatModel(RuntimeException exception) {
            this.response = null;
            this.exception = exception;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            if (exception != null) {
                throw exception;
            }
            return ChatResponse.text(response);
        }
    }
}
