package io.jam.agent.trace;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.common.event.AgentEvent;
import io.jam.common.event.EventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persists the full run trajectory as JSONL: every event on the bus is appended as one
 * line and flushed immediately, so a crash mid-run never corrupts earlier lines.
 * Trace write failures never break the main loop.
 */
public class JsonlTraceExporter implements AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(JsonlTraceExporter.class);

    private final Path path;
    private final BufferedWriter writer;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicLong seq = new AtomicLong();
    private final AutoCloseable subscription;

    public JsonlTraceExporter(EventBus eventBus, Path path) throws IOException {
        this.path = path.toAbsolutePath();
        if (this.path.getParent() != null) {
            Files.createDirectories(this.path.getParent());
        }
        this.writer = Files.newBufferedWriter(this.path, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        this.subscription = eventBus.subscribe(AgentEvent.ALL, this::onEvent);
        LOG.info("jsonl trace exporter started, writing to {}", this.path);
    }

    public Path path() {
        return path;
    }

    private synchronized void onEvent(AgentEvent event) {
        try {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("seq", seq.incrementAndGet());
            line.put("ts", event.getTimestamp());
            line.put("topic", event.getTopic());
            line.put("sessionId", event.getSessionId());
            line.put("payload", event.getPayload());
            writer.write(mapper.writeValueAsString(line));
            writer.newLine();
            writer.flush();
        } catch (Exception e) {
            LOG.warn("failed to write trace event, skipped. topic={} error={}", event.getTopic(), e.toString());
        }
    }

    @Override
    public void close() {
        try {
            subscription.close();
        } catch (Exception e) {
            LOG.debug("trace subscription close failed: {}", e.toString());
        }
        try {
            writer.close();
        } catch (IOException e) {
            LOG.debug("trace writer close failed: {}", e.toString());
        }
    }
}
