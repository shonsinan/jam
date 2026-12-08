package io.jam.agent;

/**
 * Security sandbox level controlling tool visibility and file-system boundaries.
 *
 * <ul>
 *   <li>{@link #LOCAL} — full access to the host computer. Shell and file tools are available
 *       (subject to per-invocation approval). No path restrictions.</li>
 *   <li>{@link #WORKSPACE} — restricted to the current workspace directory and its sub-directories.
 *       Shell tool runs with cwd locked to the workspace; path traversal outside the workspace
 *       is blocked.</li>
 *   <li>{@link #CLOUD} — zero file-system access. Shell and file tools are hidden entirely;
 *       only API-level tools (web search, memory, calculator) remain visible.</li>
 * </ul>
 */
public enum SandboxLevel {

    /** Full trust: all tools available, no path restrictions. */
    LOCAL,

    /** Workspace trust: tools available but file operations confined to the workspace directory. */
    WORKSPACE,

    /** Zero trust: no file-system or shell access. Only API-level tools. */
    CLOUD;

    /**
     * Parses a sandbox level from a case-insensitive string. Defaults to {@link #WORKSPACE}
     * for null/blank/unrecognized values (safe default).
     */
    public static SandboxLevel parse(String value) {
        if (value == null || value.isBlank()) {
            return WORKSPACE;
        }
        return switch (value.trim().toLowerCase()) {
            case "local", "full", "full-trust" -> LOCAL;
            case "cloud", "sandboxed", "api-only", "zero-trust" -> CLOUD;
            default -> WORKSPACE;
        };
    }

    /**
     * Returns the set of tool names that are forbidden at this sandbox level.
     */
    public java.util.Set<String> blockedTools() {
        return switch (this) {
            case LOCAL -> java.util.Set.of();
            case WORKSPACE -> java.util.Set.of();
            case CLOUD -> java.util.Set.of("shell");
        };
    }
}
