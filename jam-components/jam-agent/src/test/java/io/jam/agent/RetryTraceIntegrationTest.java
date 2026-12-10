package io.jam.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.agent.trace.JsonlTraceExporter;
import io.jam.common.event.DefaultEventBus;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.memory.DefaultContextAssembler;
import io.jam.memory.InMemoryMemoryStore;
import io.jam.orchestrator.plan.LlmPlanner;
import io.jam.orchestrator.reflect.DefaultReflector;
import io.jam.orchestrator.route.DefaultAgentRouter;
import io.jam.tool.DefaultToolInvoker;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test: transient fault injection + JSONL trace persistence.
 * The model fails twice with HTTP 502 (transient), then succeeds. Verifies:
 * retry count, backoff intervals (500ms/1000ms base with 30% jitter), and that
 * the trace file contains the model_retry events with delayMs payloads.
 */
class RetryTraceIntegrationTest {

    private static final Path TRACE_FILE = Path.of("target", "test-trace", "retry-trace.jsonl");
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void transientFaultRetryWithBackoffAndTrace() throws Exception {
        Files.deleteIfExists(TRACE_FILE);

        // Arrange: model fails 2x with 502, then succeeds; records call timestamps
        var model = new FaultInjectingModel(2);
        DefaultEventBus eventBus = new DefaultEventBus();

        DefaultAgentRuntime runtime = new DefaultAgentRuntime();
        runtime.setDefinition(new AgentDefinition());
        runtime.getDefinition().setSystemPrompt("You are a test agent.");
        runtime.setEventBus(eventBus);
        runtime.setToolInvoker(new DefaultToolInvoker());
        runtime.setMemoryStore(new InMemoryMemoryStore());
        runtime.setContextAssembler(new DefaultContextAssembler());
        runtime.setPlanner(new LlmPlanner());
        runtime.setActionExecutor((step, context) ->
                io.jam.orchestrator.execute.ActionResult.error("no tools in this test"));
        runtime.setReflector(new DefaultReflector());
        runtime.setModels(Map.of("test", model));
        runtime.setRouter(new DefaultAgentRouter());

        // Act: run a chat with JSONL trace exporter attached
        AgentResponse response;
        try (JsonlTraceExporter exporter = new JsonlTraceExporter(eventBus, TRACE_FILE)) {
            response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));
        }

        // Assert 1: recovered after retries
        assertTrue(response.content().contains("恢复成功"),
                "should recover after 2 transient failures, got: " + response.content());
        assertEquals(3, model.timestamps.size(),
                "expected 1 initial call + 2 retries, got: " + model.timestamps.size());

        // Assert 2: backoff intervals — attempt1 gap in (350ms, 620ms], attempt2 gap in (690ms, 1150ms]
        long gap1 = model.timestamps.get(1) - model.timestamps.get(0);
        long gap2 = model.timestamps.get(2) - model.timestamps.get(1);
        assertTrue(gap1 >= 340 && gap1 <= 620,
                "first retry gap should be ~500ms with 30% jitter, got: " + gap1 + "ms");
        assertTrue(gap2 >= 680 && gap2 <= 1150,
                "second retry gap should be ~1000ms with 30% jitter, got: " + gap2 + "ms");

        // Assert 3: trace file contains model_retry events with delayMs
        List<String> lines = Files.readAllLines(TRACE_FILE);
        assertFalse(lines.isEmpty(), "trace file should not be empty");
        List<JsonNode> retryEvents = new ArrayList<>();
        List<String> topics = new ArrayList<>();
        for (String line : lines) {
            JsonNode node = mapper.readTree(line);
            topics.add(node.path("topic").asText());
            if ("model_retry".equals(node.path("topic").asText())) {
                retryEvents.add(node);
            }
        }
        assertEquals(2, retryEvents.size(),
                "trace should contain 2 model_retry events, topics: " + topics);
        assertEquals(1, retryEvents.get(0).path("payload").path("attempt").asInt());
        assertEquals(2, retryEvents.get(1).path("payload").path("attempt").asInt());
        assertTrue(retryEvents.get(0).path("payload").path("delayMs").asLong() > 0,
                "retry event should carry the backoff delayMs");
        assertTrue(topics.contains("session.end"), "trace should end with session.end, got: " + topics);
    }

    /** Model that throws 502 for the first N calls, then returns a fixed answer. */
    private static class FaultInjectingModel implements ChatModel {
        private final int failTimes;
        private final List<Long> timestamps = new ArrayList<>();
        private int calls = 0;

        FaultInjectingModel(int failTimes) {
            this.failTimes = failTimes;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            timestamps.add(System.currentTimeMillis());
            calls++;
            if (calls <= failTimes) {
                throw new RuntimeException("Model request failed with status 502: Bad Gateway");
            }
            return ChatResponse.text("恢复成功");
        }
    }
}
