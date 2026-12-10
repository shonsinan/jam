package io.jam.llm.openai;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.llm.Usage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies usage normalization (chapter 03): OpenAI prompt_tokens includes cache reads,
 * so cached_tokens must be subtracted into cache_read — fresh input and cache reads are
 * priced differently (~0.1x), mixing them corrupts cost accounting.
 */
class OpenAiChatModelTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void cachedTokensAreSubtractedFromFreshInput() throws Exception {
        var node = mapper.readTree("""
                {"prompt_tokens": 1000, "completion_tokens": 50,
                 "prompt_tokens_details": {"cached_tokens": 600}}
                """);

        Usage usage = OpenAiChatModel.parseUsage(node);

        assertEquals(400, usage.promptTokens(), "fresh input = prompt_tokens - cached_tokens");
        assertEquals(600, usage.cacheReadTokens());
        assertEquals(0, usage.cacheCreationTokens(), "OpenAI does not report cache creation");
        assertEquals(50, usage.completionTokens());
        assertEquals(1000, usage.totalInputTokens(), "total input = fresh + cache read");
    }

    @Test
    void missingCacheDetailsMeansNoCache() throws Exception {
        var node = mapper.readTree("""
                {"prompt_tokens": 800, "completion_tokens": 20}
                """);

        Usage usage = OpenAiChatModel.parseUsage(node);

        assertEquals(800, usage.promptTokens());
        assertEquals(0, usage.cacheReadTokens());
    }

    @Test
    void deepseekCacheHitTokensAreRecognized() throws Exception {
        // DeepSeek returns prompt_cache_hit_tokens / prompt_cache_miss_tokens instead of
        // the OpenAI-style prompt_tokens_details — cache reads must not be lost
        var node = mapper.readTree("""
                {"prompt_tokens": 1200, "completion_tokens": 30,
                 "prompt_cache_hit_tokens": 900, "prompt_cache_miss_tokens": 300}
                """);

        Usage usage = OpenAiChatModel.parseUsage(node);

        assertEquals(300, usage.promptTokens(), "fresh input = prompt_tokens - cache_hit");
        assertEquals(900, usage.cacheReadTokens());
        assertEquals(30, usage.completionTokens());
    }

    @Test
    void missingUsageNodeYieldsEmpty() {
        assertEquals(Usage.empty(), OpenAiChatModel.parseUsage(null));
        assertEquals(Usage.empty(), OpenAiChatModel.parseUsage(mapper.missingNode()));
    }

    @Test
    void fullResponseParsesUsageThrough() throws Exception {
        var model = new OpenAiChatModel(io.jam.llm.ModelOptions.mock());
        var body = """
                {"choices": [{"message": {"content": "ok"}, "finish_reason": "stop"}],
                 "usage": {"prompt_tokens": 500, "completion_tokens": 10,
                           "prompt_tokens_details": {"cached_tokens": 300}}}
                """;

        var response = model.parse(body);

        assertEquals(200, response.usage().promptTokens());
        assertEquals(300, response.usage().cacheReadTokens());
    }
}
