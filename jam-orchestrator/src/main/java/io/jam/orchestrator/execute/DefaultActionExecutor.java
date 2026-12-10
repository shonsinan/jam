package io.jam.orchestrator.execute;

import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.ToolSpec;
import io.jam.orchestrator.plan.PlanStep;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Map;

/**
 * Default executor supporting {@code tool} and {@code model} step types.
 */
public class DefaultActionExecutor implements ActionExecutor {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultActionExecutor.class);
    private static final String ATTR_MEMORY_SCOPE = "memoryScope";

    @Override
    public ActionResult execute(PlanStep step, ExecutionContext context) {
        return switch (step.type()) {
            case "tool" -> executeTool(step, context);
            case "model", "respond" -> executeModel(context);
            default -> ActionResult.ok("skipped:" + step.type());
        };
    }

    private ActionResult executeTool(PlanStep step, ExecutionContext context) {
        Object toolName = step.params().get("tool");
        if (toolName == null) {
            return ActionResult.error("missing tool parameter");
        }
        Map<String, Object> arguments = step.params().get("arguments") instanceof Map<?, ?> raw
                ? cast(raw)
                : Map.of();
        Map<String, Object> attrs = new java.util.LinkedHashMap<>();
        if (!context.memoryScope().isBlank()) {
            attrs.put(ATTR_MEMORY_SCOPE, context.memoryScope());
        }
        attrs.putAll(context.sandboxAttrs());
        ToolContext toolContext = new ToolContext(context.sessionId(), attrs, context.toolPermission());
        LOG.debug("executeTool tool={} sessionId={} memoryScope={} attrs={}",
                toolName, context.sessionId(), context.memoryScope(), attrs);
        ToolResult result = context.toolInvoker().invoke(
                String.valueOf(toolName), arguments, toolContext);
        return result.success() ? ActionResult.ok(result.content()) : ActionResult.error(result.recoveryText());
    }

    private ActionResult executeModel(ExecutionContext context) {
        List<ToolSpec> specs = context.tools().stream()
                .map(this::toSpec)
                .toList();
        ChatResponse response = context.model().chat(ChatRequest.builder()
                .messages(context.messages())
                .tools(specs)
                .build());
        return ActionResult.ok(response.content() == null ? "" : response.content());
    }

    private ToolSpec toSpec(ToolDescriptor descriptor) {
        return ToolSpec.of(descriptor.name(), descriptor.description(), descriptor.parametersJson());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> cast(Map<?, ?> raw) {
        return (Map<String, Object>) raw;
    }
}
