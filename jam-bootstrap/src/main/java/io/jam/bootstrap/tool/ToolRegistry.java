package io.jam.bootstrap.tool;

import io.jam.tool.Tool;
import io.jam.tool.ToolProvider;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Aggregates tool providers (built-in, skill, MCP, capability host) and can accept new providers at
 * runtime.
 */
public class ToolRegistry implements ToolProvider {

    private final List<ToolProvider> providers = new CopyOnWriteArrayList<>();

    public void addProvider(ToolProvider provider) {
        if (provider != null) {
            providers.add(provider);
        }
    }

    public boolean removeProvider(ToolProvider provider) {
        return providers.remove(provider);
    }

    public List<ToolProvider> providers() {
        return List.copyOf(providers);
    }

    @Override
    public String name() {
        return "registry";
    }

    @Override
    public List<Tool> tools() {
        List<Tool> tools = new ArrayList<>();
        for (ToolProvider provider : providers) {
            tools.addAll(provider.tools());
        }
        return tools;
    }
}
