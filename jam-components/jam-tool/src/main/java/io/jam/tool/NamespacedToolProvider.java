package io.jam.tool;

/**
 * A provider whose tools belong to a namespace (e.g. an MCP server id). When the same tool name
 * appears in multiple providers, the invoker exposes only qualified names of the form
 * {@code namespace.tool}; the bare name is rejected with a suggestion listing the candidates.
 * Forwarding to the origin always uses the bare name — the namespace is host-side only.
 */
public interface NamespacedToolProvider extends ToolProvider {

    /** Namespace prepended to colliding tool names; must be non-blank and unique per provider. */
    String namespace();
}
