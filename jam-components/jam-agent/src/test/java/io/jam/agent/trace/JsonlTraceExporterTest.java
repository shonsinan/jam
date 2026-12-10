package io.jam.agent.trace;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.common.event.AgentEvent;
import io.jam.common.event.DefaultEventBus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies JSONL trace persistence: every bus event becomes one complete line,
 * flushed immediately, parseable line-by-line after the run.
 */
class JsonlTraceExporterTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void eventsAreWrittenAsJsonlLines(@TempDir Path tempDir) throws Exception {
        Path traceFile = tempDir.resolve("trace").resolve("run.jsonl");
        DefaultEventBus bus = new DefaultEventBus();

        try (JsonlTraceExporter exporter = new JsonlTraceExporter(bus, traceFile)) {
            bus.publish(AgentEvent.of("before_model_call", "s1", Map.of("step", 1)));
            bus.publish(AgentEvent.of("tool_after", "s1", Map.of("tool", "shell", "result", "executed: echo hi")));
            bus.publish(AgentEvent.of("session_end", "s1", "最终答案"));
        }

        List<String> lines = Files.readAllLines(traceFile);
        assertEquals(3, lines.size(), "every event should be one line, got: " + lines);

        // Each line is a complete, parseable JSON object with seq/topic/sessionId/payload
        for (int i = 0; i < lines.size(); i++) {
            JsonNode node = mapper.readTree(lines.get(i));
            assertEquals(i + 1, node.path("seq").asLong(), "seq should be monotonic");
            assertTrue(node.path("ts").asLong() > 0, "timestamp should be present");
            assertEquals("s1", node.path("sessionId").asText());
        }
        assertEquals("before_model_call", mapper.readTree(lines.get(0)).path("topic").asText());
        assertEquals("tool_after", mapper.readTree(lines.get(1)).path("topic").asText());
        assertEquals("executed: echo hi",
                mapper.readTree(lines.get(1)).path("payload").path("result").asText());
        assertEquals("session_end", mapper.readTree(lines.get(2)).path("topic").asText());
    }

    @Test
    void unsubscribedAfterClose(@TempDir Path tempDir) throws Exception {
        Path traceFile = tempDir.resolve("run.jsonl");
        DefaultEventBus bus = new DefaultEventBus();

        JsonlTraceExporter exporter = new JsonlTraceExporter(bus, traceFile);
        bus.publish(AgentEvent.of("before_model_call", "s1", Map.of("step", 1)));
        exporter.close();
        bus.publish(AgentEvent.of("session_end", "s1", "不应写入"));

        List<String> lines = Files.readAllLines(traceFile);
        assertEquals(1, lines.size(), "events after close must not be written, got: " + lines);
    }
}
