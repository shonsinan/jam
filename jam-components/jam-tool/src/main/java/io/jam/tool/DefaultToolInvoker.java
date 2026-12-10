package io.jam.tool;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default tool invoker that aggregates providers and enforces the allow list, runtime argument
 * contract, session tool permission ceiling and idempotency for side-effecting tools.
 *
 * <p>Name collisions across {@link NamespacedToolProvider}s are exposed only under qualified
 * names ({@code namespace.tool}); calling the bare name is rejected with a suggestion listing
 * the qualified candidates. The origin tool is always invoked with its bare registered name —
 * the qualifier is a host-side naming device only.
 */
public class DefaultToolInvoker implements ToolInvoker {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultToolInvoker.class);

    private final ToolArgumentValidator validator = new ToolArgumentValidator();
    private final Map<IdempotencyToken, ToolResult> idempotentResults = new ConcurrentHashMap<>();
    private final Map<IdempotencyToken, Object> idempotencyLocks = new ConcurrentHashMap<>();
    private volatile List<ToolProvider> providers = List.of();
    private volatile Set<String> allowedTools = Set.of();
    private volatile Map<String, IndexedTool> index;
    private volatile Map<String, List<String>> conflicts = Map.of();

    @Override
    public void setToolProviders(Collection<ToolProvider> providers) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
        this.index = null;
    }

    public void addProvider(ToolProvider provider) {
        List<ToolProvider> list = new ArrayList<>(providers);
        list.add(provider);
        setToolProviders(list);
    }

    @Override
    public void setAllowedTools(Collection<String> names) {
        this.allowedTools = names == null || names.isEmpty() ? Set.of() : Set.copyOf(names);
        this.index = null;
    }

    @Override
    public ToolResult invoke(String toolName, Map<String, Object> arguments, ToolContext context) {
        IndexedTool indexed = index().get(toolName);
        if (indexed == null) {
            List<String> candidates = conflicts.get(toolName);
            if (candidates != null) {
                return ToolResult.error(
                        "工具名 '" + toolName + "' 在多个服务上存在，裸名不可调用",
                        "改用限定名后重试: " + String.join("、", candidates),
                        "conflict=" + toolName + "; candidates=" + candidates);
            }
            return ToolResult.error("Tool not available: " + toolName,
                    "Choose an enabled tool from the current tool list, or ask the user to activate it");
        }
        ToolDescriptor descriptor = indexed.tool().descriptor();
        ToolPermission granted = context.permission();
        if (!granted.allows(descriptor.permission())) {
            return ToolResult.error(
                    "工具 '" + toolName + "' 需要 " + descriptor.permission().id()
                            + " 权限，当前会话工具权限上限为 " + granted.id(),
                    "改用只读替代工具，或将当前会话的 tool-permission 提升到 "
                            + descriptor.permission().id() + " 后重试",
                    "required=" + descriptor.permission().id() + "; granted=" + granted.id());
        }
        Map<String, Object> supplied = arguments == null ? Map.of() : arguments;
        Map<String, Object> businessArguments = new LinkedHashMap<>(supplied);
        Object rawKey = businessArguments.remove(IDEMPOTENCY_KEY);
        ToolArgumentValidator.Validation validation = validator.validate(indexed.schema(), businessArguments);
        if (!validation.success()) {
            return validation.error();
        }
        String idempotencyKey = rawKey == null ? "" : rawKey.toString().trim();
        if (descriptor.idempotent() && descriptor.permission() != ToolPermission.READ
                && !idempotencyKey.isEmpty()) {
            return invokeIdempotent(indexed.tool(), validation.arguments(), context, idempotencyKey);
        }
        return execute(indexed.tool(), validation.arguments(), context);
    }

    private ToolResult invokeIdempotent(Tool tool, Map<String, Object> arguments,
            ToolContext context, String idempotencyKey) {
        IdempotencyToken token = new IdempotencyToken(
                context.sessionId(), tool.descriptor().name(), idempotencyKey);
        ToolResult existing = idempotentResults.get(token);
        if (existing != null) {
            return existing;
        }
        Object lock = idempotencyLocks.computeIfAbsent(token, ignored -> new Object());
        try {
            synchronized (lock) {
                existing = idempotentResults.get(token);
                if (existing != null) {
                    return existing;
                }
                ToolResult result = execute(tool, arguments, context);
                if (result.success()) {
                    idempotentResults.put(token, result);
                }
                return result;
            }
        } finally {
            idempotencyLocks.remove(token, lock);
        }
    }

    private ToolResult execute(Tool tool, Map<String, Object> arguments, ToolContext context) {
        try {
            // The origin tool is always invoked with its bare registered name; the qualifier is
            // a host-side naming device and must not leak to the remote server.
            return tool.call(new ToolCall(tool.descriptor().name(), arguments), context);
        } catch (Exception e) {
            LOG.warn("Tool {} failed", tool.descriptor().name(), e);
            return ToolResult.error(
                    "Tool " + tool.descriptor().name() + " failed: " + e.getMessage(),
                    "若为瞬时依赖故障可重试；否则请更换工具或检查依赖服务",
                    "tool=" + tool.descriptor().name() + "; exception=" + e.getClass().getName()
                            + "; message=" + e.getMessage());
        }
    }

    @Override
    public List<ToolDescriptor> describe() {
        List<ToolDescriptor> descriptors = new ArrayList<>();
        for (IndexedTool tool : index().values()) {
            descriptors.add(tool.exposedTool().descriptor());
        }
        return descriptors;
    }

    @Override
    public List<Tool> tools() {
        return index().values().stream().map(IndexedTool::exposedTool).toList();
    }

    private Map<String, IndexedTool> index() {
        Map<String, IndexedTool> current = index;
        if (current != null && !catalogRefreshDue()) {
            return current;
        }
        synchronized (this) {
            if (index != null && !catalogRefreshDue()) {
                return index;
            }
            List<Candidate> candidates = new ArrayList<>();
            for (ToolProvider provider : providers) {
                String namespace = provider instanceof NamespacedToolProvider namespaced
                        ? namespaced.namespace() : "";
                for (Tool tool : provider.tools()) {
                    ToolDescriptor descriptor = tool.descriptor();
                    String bare = descriptor.name();
                    String qualified = namespace.isBlank() ? bare : namespace + "." + bare;
                    if (!allowedTools.isEmpty() && !allowedTools.contains(bare)
                            && !allowedTools.contains(qualified)) {
                        continue;
                    }
                    if (descriptor.permission() != ToolPermission.READ && !descriptor.idempotent()) {
                        throw new IllegalArgumentException("Non-read tool '" + bare
                                + "' must declare idempotent=true");
                    }
                    JsonNode schema;
                    try {
                        schema = validator.parseSchema(descriptor.parametersJson());
                    } catch (IllegalArgumentException e) {
                        throw new IllegalArgumentException(
                                "Invalid contract for tool '" + bare + "': " + e.getMessage(), e);
                    }
                    candidates.add(new Candidate(tool, schema, bare, namespace));
                }
            }
            Map<String, List<Candidate>> byName = new LinkedHashMap<>();
            for (Candidate candidate : candidates) {
                byName.computeIfAbsent(candidate.bareName(), ignored -> new ArrayList<>())
                        .add(candidate);
            }
            Map<String, IndexedTool> built = new LinkedHashMap<>();
            Map<String, List<String>> conflictMap = new LinkedHashMap<>();
            for (Map.Entry<String, List<Candidate>> entry : byName.entrySet()) {
                List<Candidate> group = entry.getValue();
                if (group.size() == 1) {
                    Candidate only = group.get(0);
                    built.put(only.bareName(), IndexedTool.expose(only, only.bareName()));
                    continue;
                }
                long distinctNamespaces = group.stream().map(Candidate::namespace)
                        .filter(ns -> !ns.isBlank()).distinct().count();
                if (distinctNamespaces == group.size()) {
                    List<String> qualifiedNames = new ArrayList<>();
                    for (Candidate candidate : group) {
                        String exposed = candidate.namespace() + "." + candidate.bareName();
                        built.put(exposed, IndexedTool.expose(candidate, exposed));
                        qualifiedNames.add(exposed);
                    }
                    Collections.sort(qualifiedNames);
                    conflictMap.put(entry.getKey(), List.copyOf(qualifiedNames));
                    LOG.warn("tool name conflict '{}': exposed only as qualified names {}",
                            entry.getKey(), qualifiedNames);
                } else {
                    // Legacy behaviour for providers without namespaces: last registration wins.
                    Candidate last = group.get(group.size() - 1);
                    LOG.warn("tool name '{}' registered by multiple providers without namespaces; "
                            + "the last registration wins", entry.getKey());
                    built.put(last.bareName(), IndexedTool.expose(last, last.bareName()));
                }
            }
            conflicts = Map.copyOf(conflictMap);
            index = built;
            return built;
        }
    }

    /** Any provider reporting a stale catalog (e.g. an expired MCP listing TTL) forces a re-index. */
    private boolean catalogRefreshDue() {
        for (ToolProvider provider : providers) {
            if (provider.catalogStale()) {
                return true;
            }
        }
        return false;
    }

    private record Candidate(Tool tool, JsonNode schema, String bareName, String namespace) {
    }

    private record IndexedTool(Tool tool, Tool exposedTool, JsonNode schema) {

        static IndexedTool expose(Candidate candidate, String exposedName) {
            Tool original = candidate.tool();
            ToolDescriptor originalDescriptor = original.descriptor();
            if (exposedName.equals(originalDescriptor.name())) {
                return new IndexedTool(original, original, candidate.schema());
            }
            ToolDescriptor exposed = originalDescriptor.descriptionTemplate() != null
                    ? ToolDescriptor.structured(exposedName, originalDescriptor.descriptionTemplate(),
                            originalDescriptor.parametersJson(), originalDescriptor.permission(),
                            originalDescriptor.idempotent())
                    : ToolDescriptor.of(exposedName, originalDescriptor.description(),
                            originalDescriptor.parametersJson(), originalDescriptor.permission(),
                            originalDescriptor.idempotent());
            return new IndexedTool(original, new RenamedTool(original, exposed), candidate.schema());
        }
    }

    /** View of a tool under its qualified name; execution still delegates with the bare name. */
    private record RenamedTool(Tool delegate, ToolDescriptor exposed) implements Tool {

        @Override
        public ToolDescriptor descriptor() {
            return exposed;
        }

        @Override
        public ToolUi ui() {
            return delegate.ui();
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            return delegate.call(call, context);
        }
    }

    private record IdempotencyToken(String sessionId, String toolName, String key) {
    }
}
