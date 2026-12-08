package io.jam.bootstrap.control;

import io.jam.capability.api.CapabilityAction;
import io.jam.capability.loader.CapabilityRegistry;
import io.jam.capability.loader.LoadedCapability;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Exposes capability actions as tools and dispatches privileged action invocations. The action body
 * runs with a permission guarded {@link io.jam.capability.api.CapabilityContext}.
 */
public class CapabilityHost implements ToolProvider {

    private final CapabilityRegistry registry;
    private final Map<String, ActionBinding> bindings = new ConcurrentHashMap<>();

    public CapabilityHost(CapabilityRegistry registry) {
        this.registry = registry;
    }

    public synchronized void refresh() {
        bindings.clear();
        for (LoadedCapability loaded : registry.list()) {
            for (CapabilityAction action : loaded.capability().actions()) {
                ActionBinding binding = new ActionBinding(loaded, action);
                bindings.put(action.name(), binding);
            }
        }
    }

    public Object invokeAction(String capabilityId, String actionName, Map<String, Object> arguments) {
        ActionBinding binding = bindings.get(actionName);
        if (binding == null) {
            throw new IllegalArgumentException("Unknown capability action: " + actionName);
        }
        if (capabilityId != null && !capabilityId.equals(binding.loaded.manifest().id)) {
            throw new IllegalArgumentException("Action '" + actionName + "' does not belong to capability '"
                    + capabilityId + "'");
        }
        return binding.action.invoke(arguments == null ? Map.of() : arguments, binding.loaded.context());
    }

    @Override
    public String name() {
        return "capability";
    }

    @Override
    public List<Tool> tools() {
        List<Tool> tools = new ArrayList<>(bindings.size());
        for (ActionBinding binding : bindings.values()) {
            tools.add(binding);
        }
        return tools;
    }

    private static final class ActionBinding implements Tool {

        private final LoadedCapability loaded;
        private final CapabilityAction action;

        private ActionBinding(LoadedCapability loaded, CapabilityAction action) {
            this.loaded = loaded;
            this.action = action;
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of(action.name(), action.description(), action.parametersJson());
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            try {
                Object value = action.invoke(call.arguments(), loaded.context());
                return ToolResult.ok(value == null ? "" : String.valueOf(value));
            } catch (RuntimeException e) {
                return ToolResult.error("Capability action " + action.name() + " failed: " + e.getMessage());
            }
        }
    }
}
