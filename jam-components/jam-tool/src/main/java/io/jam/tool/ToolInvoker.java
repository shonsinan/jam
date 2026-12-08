package io.jam.tool;

import io.jam.common.extension.SPI;

import java.util.List;
import java.util.Map;

/**
 * Invokes tools by name with allow-list enforcement.
 */
@SPI("default")
public interface ToolInvoker {

    ToolResult invoke(String toolName, Map<String, Object> arguments, ToolContext context);

    List<ToolDescriptor> describe();

    /**
     * Tools currently registered and allowed, including their UI declarations.
     */
    default List<Tool> tools() {
        return List.of();
    }
}
