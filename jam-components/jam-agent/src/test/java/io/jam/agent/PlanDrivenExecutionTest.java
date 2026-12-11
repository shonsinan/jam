package io.jam.agent;

import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.Role;
import io.jam.llm.ToolCall;
import io.jam.memory.DefaultContextAssembler;
import io.jam.memory.InMemoryMemoryStore;
import io.jam.orchestrator.execute.ActionExecutor;
import io.jam.orchestrator.execute.ActionResult;
import io.jam.orchestrator.execute.ExecutionContext;
import io.jam.orchestrator.plan.LlmPlanner;
import io.jam.orchestrator.plan.PlanStep;
import io.jam.orchestrator.reflect.DefaultReflector;
import io.jam.orchestrator.route.DefaultAgentRouter;
import io.jam.tool.DefaultToolInvoker;
import io.jam.tool.Tool;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests plan-driven execution mode in {@link DefaultAgentRuntime}. When
 * {@code definition.isPlanDriven()} returns true, the runtime calls
 * {@code executePlanDriven()} which iterates over Plan steps sequentially
 * instead of entering the model loop.
 */
class PlanDrivenExecutionTest {

    @Test
    void singleRespondStepProducesAnswer() {
        // Arrange: simple input "hi" (< 80 chars, no complex keywords) → single "respond" step
        var model = new ScriptedModel(List.of(
                ChatResponse.text("Hello from plan")));
        var runtime = buildRuntime(model, new EchoTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("hi"));

        // Assert: the single respond step produces the final answer
        assertTrue(response.content().contains("Hello from plan"),
                "expected answer from plan, got: " + response.content());
        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
        assertEquals(1, response.steps(),
                "expected 1 step for simple input, got: " + response.steps());
    }

    @Test
    void complexInputGeneratesMultiStepPlan() {
        // Arrange: long input (> 80 chars) triggers multi-step plan (think → think → respond)
        // No tools registered so PlanValidator does not reject "think" step types
        String longInput = "a".repeat(81);
        var model = new ScriptedModel(List.of(
                ChatResponse.text("Thinking about it"),
                ChatResponse.text("More analysis"),
                ChatResponse.text("Final answer")));
        var runtime = buildRuntime(model);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of(longInput));

        // Assert: multi-step plan executed, last model response is the answer
        assertTrue(response.steps() >= 2,
                "expected at least 2 steps for complex input, got: " + response.steps());
        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
        assertTrue(response.content().contains("Final answer"),
                "expected last model response as answer, got: " + response.content());
    }

    @Test
    void thinkStepAppendsSystemMessage() {
        // Arrange: long input triggers multi-step plan; think step output appended as system message
        // No tools registered so PlanValidator does not reject "think" step types
        String longInput = "a".repeat(81);
        var model = new ScriptedModel(List.of(
                ChatResponse.text("Analysis complete"),
                ChatResponse.text("More analysis"),
                ChatResponse.text("Final answer")));
        var runtime = buildRuntime(model);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of(longInput));

        // Assert: a system message with "思考步骤: Analysis complete" was appended
        boolean hasThinkSystemMessage = response.messages().stream()
                .anyMatch(m -> m.role() == Role.SYSTEM
                        && m.content() != null
                        && m.content().contains("思考步骤: Analysis complete"));
        assertTrue(hasThinkSystemMessage,
                "think step should append a system message with '思考步骤: Analysis complete'");
    }

    @Test
    void toolStepExecutesToolCalls() {
        // Arrange: long input with web_search tool available → plan includes a "tool" step.
        // Dummy "think" and "tool" tools are registered so PlanValidator accepts those step types.
        String longInput = "a".repeat(81);
        var model = new ScriptedModel(List.of(
                ChatResponse.text("Analysis"),                                   // think step
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "web_search",
                        "{\"query\":\"test\"}"))),                               // tool step
                ChatResponse.text("Synthesis"),                                  // think step
                ChatResponse.text("Final answer")));                             // respond step
        var runtime = buildRuntime(model, List.of(
                new DummyTool("think"), new DummyTool("tool"), new SearchTool()));

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of(longInput));

        // Assert: tool result appears in messages, execution completes normally
        boolean hasSearchResult = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("search result"));
        assertTrue(hasSearchResult,
                "tool result should appear in messages, got: " + response.content());
        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
    }

    @Test
    void modelErrorInPlanDrivenExitsControlled() {
        // Arrange: model fails with transient 502 errors on all retry attempts
        var model = new ScriptedModel(List.of(
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                ChatResponse.text("should not reach")));
        var runtime = buildRuntime(model, new EchoTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("hi"));

        // Assert: retries exhausted → controlled exit with model_error
        assertEquals("model_error", response.finishReason(),
                "expected model_error after retries exhausted, got: " + response.finishReason());
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private DefaultAgentRuntime buildRuntime(ChatModel model) {
        return buildRuntime(Map.of("test", model), "", List.of(), new InMemoryMemoryStore());
    }

    private DefaultAgentRuntime buildRuntime(ChatModel model, Tool tool) {
        return buildRuntime(Map.of("test", model), "", List.of(tool), new InMemoryMemoryStore());
    }

    private DefaultAgentRuntime buildRuntime(ChatModel model, List<Tool> tools) {
        return buildRuntime(Map.of("test", model), "", tools, new InMemoryMemoryStore());
    }

    private DefaultAgentRuntime buildRuntime(Map<String, ChatModel> modelsById,
            String fallbackModel, List<Tool> tools, InMemoryMemoryStore store) {
        DefaultAgentRuntime runtime = new DefaultAgentRuntime();
        runtime.setDefinition(new AgentDefinition());
        runtime.getDefinition().setSystemPrompt("test");
        runtime.getDefinition().setMaxSteps(5);
        runtime.getDefinition().setPlanDriven(true);
        if (!fallbackModel.isBlank()) {
            runtime.setFallbackModel(fallbackModel);
        }

        DefaultToolInvoker invoker = new DefaultToolInvoker();
        invoker.setToolProviders(List.of(new ToolProvider() {
            @Override
            public String name() {
                return "test";
            }

            @Override
            public List<Tool> tools() {
                return tools;
            }
        }));
        runtime.setToolInvoker(invoker);
        runtime.setMemoryStore(store);
        runtime.setContextAssembler(new DefaultContextAssembler());
        runtime.setPlanner(new LlmPlanner());
        runtime.setActionExecutor(new ActionExecutor() {
            @Override
            public ActionResult execute(PlanStep step, ExecutionContext context) {
                String toolName = (String) step.params().get("tool");
                @SuppressWarnings("unchecked")
                Map<String, Object> args = (Map<String, Object>) step.params().get("arguments");
                if (args == null) {
                    args = Map.of();
                }
                Map<String, Object> ctxAttrs = new java.util.LinkedHashMap<>();
                if (!context.memoryScope().isBlank()) {
                    ctxAttrs.put("memoryScope", context.memoryScope());
                }
                ctxAttrs.putAll(context.sandboxAttrs());
                ToolResult result = context.toolInvoker().invoke(toolName, args,
                        new ToolContext(context.sessionId(), ctxAttrs));
                return result.success()
                        ? ActionResult.ok(result.content())
                        : ActionResult.error(result.error());
            }
        });
        runtime.setReflector(new DefaultReflector());
        runtime.setModels(modelsById);
        runtime.setRouter(new DefaultAgentRouter());
        return runtime;
    }

    /** A simple echo tool that does not require approval. */
    private static class EchoTool implements Tool {
        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("echo", "desktop", "test echo", 10);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("echo", "Echo the input",
                    "{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("echo: " + call.arguments().get("text"));
        }
    }

    /** A placeholder tool whose name matches a PlanStep type so PlanValidator accepts it. */
    private static class DummyTool implements Tool {
        private final String name;

        DummyTool(String name) {
            this.name = name;
        }

        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault(name, "desktop", "dummy " + name, 10);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of(name, "Placeholder for plan step type '" + name + "'",
                    "{\"type\":\"object\",\"properties\":{}}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("dummy");
        }
    }

    /** A search tool (named "web_search" to trigger tool steps in LlmPlanner) returning "search result". */
    private static class SearchTool implements Tool {
        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("search", "desktop", "test search", 10);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("web_search", "Search the web",
                    "{\"type\":\"object\",\"properties\":{\"query\":{\"type\":\"string\"}},\"required\":[\"query\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("search result");
        }
    }

    /** Scripted model: script items are either ChatResponse (returned) or RuntimeException (thrown). */
    private static class ScriptedModel implements ChatModel {
        private final List<Object> script;
        private int index = 0;
        private int calls = 0;

        ScriptedModel(List<?> script) {
            this.script = (List<Object>) script;
        }

        int calls() {
            return calls;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            calls++;
            if (index >= script.size()) {
                return ChatResponse.text("done");
            }
            Object item = script.get(index++);
            if (item instanceof RuntimeException exception) {
                throw exception;
            }
            return (ChatResponse) item;
        }
    }
}
