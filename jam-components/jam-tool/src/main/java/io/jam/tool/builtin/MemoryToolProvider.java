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
import io.jam.tool.ToolDescription;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Exposes the layered memory as agent tools: write facts, search memory and forget a subject.
 */
public class MemoryToolProvider implements ToolProvider {

    private static final Logger LOG = LoggerFactory.getLogger(MemoryToolProvider.class);

    private MemoryStore store;

    public MemoryToolProvider() {
    }

    public MemoryToolProvider(MemoryStore store) {
        this.store = store;
    }

    @Override
    public void configure(Map<String, Object> components) {
        Object memory = components.get("memoryStore");
        if (memory instanceof MemoryStore ms) {
            this.store = ms;
        }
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
                {"type":"object","properties":{"subject":{"type":"string","description":"who or what the fact is about"},"attribute":{"type":"string","description":"the property, e.g. timezone or preference"},"value":{"type":"string","description":"the fact value"},"kind":{"type":"string","enum":["preference","decision","constraint"],"description":"fact kind, default preference","default":"preference"},"alwaysNeeded":{"type":"boolean","description":"include in the resident block, default true","default":true},"scope":{"type":"string","description":"memory scope, default default","default":""},"idempotencyKey":{"type":"string","description":"optional deduplication key for retries"}},"required":["subject","attribute","value"]}
                """;

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.structured("memory_write",
                    new ToolDescription(
                            "写入或取代一条跨会话持久事实",
                            "用户明确表达偏好、决定或约束，且后续会话仍需记住",
                            "只对当前对话有用时不要写入；查询已有记忆请用 memory_search",
                            "subject、attribute、value 必填；kind 限 preference/decision/constraint；"
                                    + "scope 默认当前会话作用域",
                            "返回写入结果与被取代的旧事实状态",
                            "缺少必填字段或记忆存储不可用时返回可纠正错误"),
                    PARAMETERS, ToolPermission.WRITE, true);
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
                {"type":"object","properties":{"query":{"type":"string","description":"keywords to recall"},"scope":{"type":"string","description":"memory scope, optional","default":""},"limit":{"type":"integer","description":"maximum facts, default 5","default":5}},"required":["query"]}
                """;

        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("记忆", "file", "检索长期记忆与最近事件", 20);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.structured("memory_search",
                    new ToolDescription(
                            "按关键词检索持久事实与最近事件",
                            "需要回忆用户偏好、决定、约束或此前发生的事件",
                            "需要查外部文档时不要用本工具，应使用 knowledge_search；"
                                    + "要写入事实请用 memory_write",
                            "query 必填；scope 默认当前作用域；limit 默认 5",
                            "返回匹配的事实与事件列表，空结果明确提示未命中",
                            "query 为空或记忆存储不可用时返回错误"),
                    PARAMETERS, ToolPermission.READ, false);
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
                {"type":"object","properties":{"subject":{"type":"string","description":"subject to forget"},"scope":{"type":"string","description":"memory scope, optional","default":""},"idempotencyKey":{"type":"string","description":"optional deduplication key for retries"}},"required":["subject"]}
                """;

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.structured("memory_forget",
                    new ToolDescription(
                            "删除某作用域下指定主题的全部记忆",
                            "用户明确要求忘记某个主题或清除相关事实与事件",
                            "只是修正事实值时用 memory_write 取代，不要删除整条主题记忆",
                            "subject 必填；scope 默认当前作用域；idempotencyKey 用于安全重试",
                            "返回删除的事实与事件数量",
                            "subject 为空或记忆存储不可用时返回错误"),
                    PARAMETERS, ToolPermission.IRREVERSIBLE, true);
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
