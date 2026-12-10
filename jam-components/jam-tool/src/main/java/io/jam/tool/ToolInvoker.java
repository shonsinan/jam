package io.jam.tool;

import io.jam.common.extension.SPI;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Invokes tools by name with allow-list enforcement, argument validation, session permission
 * ceiling and idempotency for side-effecting tools.
 *
 * <p>Implementations are loaded via the {@code @SPI} extension mechanism. The assembler calls
 * {@link #setToolProviders} and {@link #setAllowedTools} through the interface — no cast to a
 * concrete class is needed.
 */
@SPI("default")
public interface ToolInvoker {

    /** Reserved invocation-envelope argument used to deduplicate side-effecting calls. */
    String IDEMPOTENCY_KEY = "idempotencyKey";

    ToolResult invoke(String toolName, Map<String, Object> arguments, ToolContext context);

    List<ToolDescriptor> describe();

    /**
     * Tools currently registered and allowed, including their UI declarations.
     */
    default List<Tool> tools() {
        return List.of();
    }

    /** Sets the providers whose tools form the invokable catalog; clears the internal index. */
    default void setToolProviders(Collection<ToolProvider> providers) {
        // default no-op for implementations that do not aggregate providers
    }

    /** Sets the allow-list; an empty or null collection means no restriction. */
    default void setAllowedTools(Collection<String> names) {
        // default no-op for implementations that do not enforce an allow-list
    }
}
