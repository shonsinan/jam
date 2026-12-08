package io.jam.tool;

import io.jam.common.extension.SPI;

import java.util.List;

/**
 * Discovers tools. Implementations include built-in tools, skill directories and MCP servers.
 */
@SPI
public interface ToolProvider {

    String name();

    List<Tool> tools();
}
