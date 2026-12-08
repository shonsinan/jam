package io.jam.tool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Default tool invoker that aggregates providers and enforces a per-agent allow list.
 */
public class DefaultToolInvoker implements ToolInvoker {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultToolInvoker.class);

    private volatile List<ToolProvider> providers = List.of();
    private volatile Set<String> allowedTools = Set.of();
    private volatile Map<String, Tool> index;

    public void setToolProviders(Collection<ToolProvider> providers) {
        this.providers = providers == null ? List.of() : List.copyOf(providers);
        this.index = null;
    }

    public void addProvider(ToolProvider provider) {
        List<ToolProvider> list = new ArrayList<>(providers);
        list.add(provider);
        setToolProviders(list);
    }

    public void setAllowedTools(Collection<String> names) {
        this.allowedTools = names == null || names.isEmpty() ? Set.of() : Set.copyOf(names);
        this.index = null;
    }

    @Override
    public ToolResult invoke(String toolName, Map<String, Object> arguments, ToolContext context) {
        Tool tool = index().get(toolName);
        if (tool == null) {
            return ToolResult.error("Tool not available: " + toolName);
        }
        try {
            return tool.call(new ToolCall(toolName, arguments), context);
        } catch (Exception e) {
            LOG.warn("Tool {} failed", toolName, e);
            return ToolResult.error("Tool " + toolName + " failed: " + e.getMessage());
        }
    }

    @Override
    public List<ToolDescriptor> describe() {
        List<ToolDescriptor> descriptors = new ArrayList<>();
        for (Tool tool : index().values()) {
            descriptors.add(tool.descriptor());
        }
        return descriptors;
    }

    @Override
    public List<Tool> tools() {
        return List.copyOf(index().values());
    }

    private Map<String, Tool> index() {
        Map<String, Tool> current = index;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (index != null) {
                return index;
            }
            Map<String, Tool> built = new LinkedHashMap<>();
            for (ToolProvider provider : providers) {
                for (Tool tool : provider.tools()) {
                    String name = tool.descriptor().name();
                    if (!allowedTools.isEmpty() && !allowedTools.contains(name)) {
                        continue;
                    }
                    built.put(name, tool);
                }
            }
            index = built;
            return built;
        }
    }
}
