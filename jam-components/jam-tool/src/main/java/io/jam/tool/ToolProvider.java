package io.jam.tool;

import io.jam.common.extension.SPI;

import java.util.List;
import java.util.Map;

/**
 * Discovers tools. Implementations include built-in tools, skill directories and MCP servers.
 *
 * <p>Providers are loaded via the {@code @SPI} extension mechanism. After instantiation the
 * assembler calls {@link #configure(Map)} with the assembled component map, so providers that
 * need runtime dependencies (e.g. a {@code MemoryStore}) can pull them without a hardcoded
 * constructor — and the assembler never casts to a concrete provider class.
 */
@SPI
public interface ToolProvider {

    String name();

    List<Tool> tools();

    /**
     * Called by the assembler after instantiation with the full component map. Providers that
     * do not need external dependencies leave the default no-op.
     *
     * @param components assembled runtime components keyed by role name (e.g. "memoryStore",
     *                   "config"); implementations pick what they need and ignore the rest
     */
    default void configure(Map<String, Object> components) {
        // no-op
    }

    /**
     * True when the catalog previously returned by {@link #tools()} is stale and consumers
     * should re-pull it (e.g. an MCP listing whose server-declared TTL has expired). Static
     * providers keep the default.
     */
    default boolean catalogStale() {
        return false;
    }
}
