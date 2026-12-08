package io.jam.capability.api;

/**
 * Well known capability permissions.
 */
public final class CapabilityPermission {

    public static final String SESSION_READ = "session:read";
    public static final String MEMORY_READ = "memory:read";
    public static final String MEMORY_WRITE = "memory:write";
    public static final String MODEL_CALL = "model:call";
    public static final String TOOL_INVOKE = "tool:invoke";
    public static final String EVENT_SUBSCRIBE = "event:subscribe";
    public static final String SUBAGENT_SPAWN = "subagent:spawn";
    public static final String HOOK_REGISTER = "hook:register";

    private CapabilityPermission() {
    }
}
