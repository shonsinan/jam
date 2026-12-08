package io.jam.tool.builtin;

import io.jam.memory.Episode;
import io.jam.memory.FactKind;
import io.jam.memory.MemoryStore;
import io.jam.memory.MemoryWriteResult;
import io.jam.memory.SemanticFact;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Exposes the layered memory as agent tools: write facts, search memory and forget a subject.
 */
public class MemoryToolProvider implements ToolProvider {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryToolProvider.class);

    private final MemoryStore store;

    public MemoryToolProvider(MemoryStore store) {
        this.store = store;
    }

    private static final String ATTR_MEMORY_SCOPE = "memoryScope";

    /**
     * Resolves the effective scope: explicit tool argument first, then the per-turn attribute
     * injected by the executor, then empty (defaults to "default" inside MemoryStore).
     */
    private String resolveScope(ToolCall call, ToolContext context) {
        String explicit = string(call, "scope");
        if (!explicit.isBlank()) {
            LOG.debug("resolveScope source=explicit value={}", explicit);
            return explicit;
        }
        Object attr = context.attributes().get(ATTR_MEMORY_SCOPE);
        String resolved = attr == null ? "" : attr.toString();
        LOG.debug("resolveScope source=context-attr value={} sessionId={}", resolved, context.sessionId());
        return resolved;
    }

    @Override
    public String name() {
        return "memory";
    }

    @Override
    public List<Tool> tools() {
        return List.of(new WriteTool(), new SearchTool(), new ForgetTool());
    }

    private final class WriteTool implements Tool {

        private static final String PARAMETERS = """
                {"type":"object","properties":{"subject":{"type":"string","description":"who or what the fact is about"},"attribute":{"type":"string","description":"the property, e.g. timezone or preference"},"value":{"type":"string","description":"the fact value"},"kind":{"type":"string","enum":["preference","decision","constraint"],"description":"fact kind, default preference"},"alwaysNeeded":{"type":"boolean","description":"include in the resident block, default true"},"scope":{"type":"string","description":"memory scope, default default"}},"required":["subject","attribute","value"]}
                """;

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("memory_write",
                    "Store or replace a durable fact. The same scope+subject+attribute keeps one "
                            + "active value; the previous value is kept as a superseded version.",
                    PARAMETERS);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            if (store == null) {
                return ToolResult.error("Memory store is not available");
            }
            String subject = string(call, "subject");
            String attribute = string(call, "attribute");
            String value = string(call, "value");
            if (subject.isBlank() || attribute.isBlank() || value.isBlank()) {
                return ToolResult.error("subject, attribute and value are required");
            }
            FactKind kind = kind(string(call, "kind"));
            boolean alwaysNeeded = bool(call.arguments().get("alwaysNeeded"), true);
            String scope = resolveScope(call, context);
            SemanticFact fact = new SemanticFact("", scope, kind, subject, attribute, value, 0,
                    0.8, 1, "agent", System.currentTimeMillis(), 0, "", null, alwaysNeeded);
            MemoryWriteResult result = store.writeFact(fact);
            return ToolResult.ok("memory_write=" + result + " (" + subject + "/" + attribute
                    + "=" + value + ")");
        }
    }

    private final class SearchTool implements Tool {

        private static final String PARAMETERS = """
                {"type":"object","properties":{"query":{"type":"string","description":"keywords to recall"},"scope":{"type":"string","description":"memory scope, optional"},"limit":{"type":"integer","description":"maximum facts, default 5"}},"required":["query"]}
                """;

        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("记忆", "file", "检索长期记忆与最近事件", 20);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("memory_search",
                    "Search durable facts and recent episodes by keyword.",
                    PARAMETERS);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            if (store == null) {
                return ToolResult.error("Memory store is not available");
            }
            String query = string(call, "query");
            String scope = resolveScope(call, context);
            int limit = intValue(call.arguments().get("limit"), 5);
            List<SemanticFact> facts = store.searchFacts(scope, query, limit);
            List<Episode> episodes = store.episodes(scope, limit);
            if (facts.isEmpty() && episodes.isEmpty()) {
                return ToolResult.ok("No memories found for '" + query + "'");
            }
            StringBuilder output = new StringBuilder("Memories for '").append(query).append("':");
            for (SemanticFact fact : facts) {
                output.append("\n- fact [").append(fact.importance()).append("] ")
                        .append(fact.subject()).append(" / ").append(fact.attribute())
                        .append(" = ").append(fact.value());
            }
            for (Episode episode : episodes) {
                output.append("\n- event ").append(episode.summary());
            }
            return ToolResult.ok(output.toString());
        }
    }

    private final class ForgetTool implements Tool {

        private static final String PARAMETERS = """
                {"type":"object","properties":{"subject":{"type":"string","description":"subject to forget"},"scope":{"type":"string","description":"memory scope, optional"}},"required":["subject"]}
                """;

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("memory_forget",
                    "Remove all facts and episodes for a subject in a scope.",
                    PARAMETERS);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            if (store == null) {
                return ToolResult.error("Memory store is not available");
            }
            String subject = string(call, "subject");
            if (subject.isBlank()) {
                return ToolResult.error("subject is required");
            }
            int removed = store.purgeSubject(resolveScope(call, context), subject);
            return ToolResult.ok("Removed " + removed + " memory item(s) for '" + subject + "'");
        }
    }

    private String string(ToolCall call, String name) {
        Object value = call.arguments().get(name);
        return value == null ? "" : value.toString().trim();
    }

    private boolean bool(Object value, boolean fallback) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value != null) {
            return Boolean.parseBoolean(value.toString());
        }
        return fallback;
    }

    private int intValue(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private FactKind kind(String value) {
        if (value == null || value.isBlank()) {
            return FactKind.PREFERENCE;
        }
        try {
            return FactKind.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return FactKind.PREFERENCE;
        }
    }
}
