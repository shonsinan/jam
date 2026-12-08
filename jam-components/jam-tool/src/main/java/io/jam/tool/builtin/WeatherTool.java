package io.jam.tool.builtin;

import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;

/**
 * Mock weather tool used by the demo.
 */
public class WeatherTool implements Tool {

    private static final String PARAMETERS = """
            {"type":"object","properties":{"city":{"type":"string","description":"city name"}},"required":["city"]}
            """;

    @Override
    public ToolDescriptor descriptor() {
        return ToolDescriptor.of("weather", "Query the mock weather of a city", PARAMETERS);
    }

    @Override
    public ToolResult call(ToolCall call, ToolContext context) {
        Object city = call.arguments().getOrDefault("city", "北京");
        return ToolResult.ok(city + " 晴，25°C（mock 数据）");
    }
}
