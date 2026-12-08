package io.jam.tool.builtin;

import io.jam.tool.Tool;
import io.jam.tool.ToolProvider;

import java.util.List;

/**
 * Registers the built-in tools.
 */
public class BuiltinToolProvider implements ToolProvider {

    private final List<Tool> tools = List.of(new CalculatorTool(), new WeatherTool(),
            new WebSearchTool(), new ShellTool());

    @Override
    public String name() {
        return "builtin";
    }

    @Override
    public List<Tool> tools() {
        return tools;
    }
}
