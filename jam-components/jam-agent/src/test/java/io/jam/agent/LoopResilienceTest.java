package io.jam.agent;

import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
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
 * Tests loop resilience (chapter 02 mechanisms): dirty arguments feedback,
 * model-call retry with transient/permanent classification, and global time budget.
 */
class LoopResilienceTest {

    @Test
    void malformedJsonArgumentsFedBackToModel() {
        // Arrange: model emits a tool call with broken JSON, then a plain text answer
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\": \"echo hi\""))), // truncated JSON
                ChatResponse.text("参数已修正")
        ));
        var runtime = buildRuntime(model, new EchoShellTool());
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("执行命令"));

        // Assert: parse error fed back as tool result, loop continues, model recovers
        boolean hasParseError = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("工具参数不是合法 JSON"));
        assertTrue(hasParseError,
                "malformed JSON should be fed back to the model, got: " + response.content());
        assertTrue(response.content().contains("参数已修正"),
                "model should recover on next turn, got: " + response.content());
    }

    @Test
    void transientModelErrorIsRetried() {
        // Arrange: model fails twice with a transient error (502), then succeeds
        var model = new ScriptedModel(List.of(
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                ChatResponse.text("恢复成功")));
        var runtime = buildRuntime(model, new EchoShellTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: retried and recovered — model was called 3 times
        assertTrue(response.content().contains("恢复成功"),
                "transient errors should be retried, got: " + response.content());
        assertEquals(3, model.calls(), "expected 1 initial + 2 retries");
    }

    @Test
    void permanentModelErrorIsNotRetried() {
        // Arrange: model fails with a permanent error (400 bad request)
        var model = new ScriptedModel(List.of(
                new RuntimeException("Model request failed with status 400"),
                ChatResponse.text("不应到达")));
        var runtime = buildRuntime(model, new EchoShellTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: no retry for permanent errors, controlled exit with model_error
        assertEquals(1, model.calls(), "permanent errors must not be retried");
        assertEquals("model_error", response.finishReason(),
                "expected model_error finish, got: " + response.finishReason());
    }

    @Test
    void transientModelErrorExhaustionEndsControlled() {
        // Arrange: model keeps failing with transient errors beyond retry budget
        var model = new ScriptedModel(List.of(
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                ChatResponse.text("不应到达")));
        var runtime = buildRuntime(model, new EchoShellTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: 3 attempts (1 + 2 retries), then controlled exit
        assertEquals(3, model.calls(), "should stop after retry budget exhausted");
        assertEquals("model_error", response.finishReason(),
                "expected model_error finish, got: " + response.finishReason());
    }

    @Test
    void retriesExhaustedDegradesToFallbackModel() {
        // Arrange: primary keeps failing with 502; fallback model succeeds on first call
        var primary = new ScriptedModel(List.of(
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502")));
        var fallback = new ScriptedModel(List.of(ChatResponse.text("fallback 恢复")));
        // Key "mock" matches the provider of ModelOptions.mock() — router hits primary precisely
        Map<String, ChatModel> modelsById = new java.util.LinkedHashMap<>();
        modelsById.put("mock", primary);
        modelsById.put("std", fallback);
        var runtime = buildRuntime(modelsById, "std", new EchoShellTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: degraded to fallback after 3 failed attempts on primary
        assertEquals(3, primary.calls(), "primary should exhaust its retry budget");
        assertEquals(1, fallback.calls(), "fallback should serve after degradation");
        assertTrue(response.content().contains("fallback 恢复"),
                "answer should come from the fallback model, got: " + response.content());
        assertEquals("stop", response.finishReason(),
                "degradation should recover normally, got: " + response.finishReason());
    }

    @Test
    void fallbackEqualToCurrentModelDoesNotDegrade() {
        // Arrange: fallback points to the SAME model — degradation must be skipped
        var primary = new ScriptedModel(List.of(
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502"),
                new RuntimeException("Model request failed with status 502")));
        var runtime = buildRuntime(Map.of("test", primary), "test", new EchoShellTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: no degradation possible — controlled model_error exit
        assertEquals(3, primary.calls(), "same-model fallback must not re-enter");
        assertEquals("model_error", response.finishReason(),
                "expected model_error when no real fallback exists, got: " + response.finishReason());
    }

    @Test
    void longToolResultIsExternalizedWithRecallPointer() {
        // Arrange: tool returns a 5000-char result, over the default 4000-char budget
        String longCommand = "x".repeat(5000);
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"" + longCommand + "\"}"))),
                ChatResponse.text("done")));
        var store = new InMemoryMemoryStore();
        var runtime = buildRuntime(Map.of("test", model), "", new EchoShellTool(), store);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("执行命令"));

        // Assert 1: context keeps a truncated head + recall pointer, not the full text
        Message toolMsg = response.messages().stream()
                .filter(m -> m.content() != null && m.content().contains("已存入长期记忆"))
                .findFirst().orElse(null);
        assertNotNull(toolMsg, "should carry a recall pointer instead of the full text");
        assertTrue(toolMsg.content().contains("memory_search"),
                "pointer should name the recall tool, got: " + toolMsg.content());
        assertTrue(toolMsg.content().length() < 5000,
                "fed-back content should be truncated, got length: " + toolMsg.content().length());

        // Assert 2: the full text is preserved in the memory store (not lost)
        boolean externalized = store.load("s1", 10).stream()
                .anyMatch(r -> r.content() != null
                        && r.content().contains("的完整输出")
                        && r.content().contains(longCommand));
        assertTrue(externalized, "full tool output should be externalized to the memory store");
    }

    @Test
    void stubToolIsLazyLoadedOnFirstCall() {
        // Arrange: threshold=1 — shell gets the full spec, calc becomes a stub
        var model = new ScriptedModel(List.of(
                // Round 1: model calls the stub tool with incomplete arguments
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "calc", "{}"))),
                // Round 2: after schema injection, model re-calls with proper arguments
                ChatResponse.toolCalls(List.of(new ToolCall("call-2", "calc",
                        "{\"expression\":\"1+1\"}"))),
                ChatResponse.text("计算结果是 2")
        ));
        var calc = new CountingCalcTool();
        var runtime = buildRuntime(Map.of("test", model), "", List.of(new EchoShellTool(), calc),
                new InMemoryMemoryStore());
        runtime.getDefinition().setToolStubThreshold(1);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("算一下 1+1"));

        // Assert 1: first call only triggered schema injection — tool NOT executed
        assertEquals(1, calc.executions(),
                "stub tool must execute only after lazy loading, got: " + calc.executions());
        // Assert 2: full schema was injected into the history tail
        boolean schemaInjected = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("完整参数定义已注入"));
        assertTrue(schemaInjected, "full schema should be injected on first stub call");
        // Assert 3: the re-call executed and the loop finished normally
        assertTrue(response.content().contains("计算结果是 2"),
                "re-called tool should execute, got: " + response.content());
    }

    @Test
    void cacheUsageEventIsPublishedPerModelCall() {
        // Arrange: capture bus events
        var bus = new io.jam.common.event.DefaultEventBus();
        List<String> topics = new java.util.ArrayList<>();
        bus.subscribe(io.jam.common.event.AgentEvent.ALL,
                event -> topics.add(event.getTopic()));
        var model = new ScriptedModel(List.of(ChatResponse.text("ok")));
        var runtime = buildRuntime(Map.of("test", model), "", new EchoShellTool(),
                new InMemoryMemoryStore());
        runtime.setEventBus(bus);

        // Act
        runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: cache.usage event published with ledger snapshot
        assertTrue(topics.contains("cache.usage"),
                "cache.usage event should be published after each model call, got: " + topics);
    }

    @Test
    void globalTimeBudgetExitsLoop() {
        // Arrange: budget = 1s; model sleeps 1.1s before returning a tool call
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo hi\"}"))),
                ChatResponse.text("不应到达")),
                1100);
        var runtime = buildRuntime(model, new EchoShellTool());
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");
        runtime.getDefinition().setTotalTimeoutSeconds(1);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("执行命令"));

        // Assert: budget exhausted at the second loop iteration
        assertEquals("timeout_budget", response.finishReason(),
                "expected timeout_budget exit, got: " + response.finishReason());
        assertEquals(1, response.steps(), "loop should stop at step 1, got: " + response.steps());
    }

    @Test
    void unlimitedTimeBudgetByDefault() {
        // Arrange: no budget configured (default 0 = no limit)
        var model = new ScriptedModel(List.of(ChatResponse.text("ok")));
        var runtime = buildRuntime(model, new EchoShellTool());

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"), AgentRequest.of("你好"));

        // Assert: normal exit
        assertEquals("stop", response.finishReason(),
                "default should have no time limit, got: " + response.finishReason());
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private DefaultAgentRuntime buildRuntime(ChatModel model, Tool tool) {
        return buildRuntime(Map.of("test", model), "", tool);
    }

    private DefaultAgentRuntime buildRuntime(Map<String, ChatModel> modelsById,
            String fallbackModel, Tool tool) {
        return buildRuntime(modelsById, fallbackModel, tool, new InMemoryMemoryStore());
    }

    private DefaultAgentRuntime buildRuntime(Map<String, ChatModel> modelsById,
            String fallbackModel, Tool tool, InMemoryMemoryStore store) {
        return buildRuntime(modelsById, fallbackModel, List.of(tool), store);
    }

    private DefaultAgentRuntime buildRuntime(Map<String, ChatModel> modelsById,
            String fallbackModel, List<Tool> tools, InMemoryMemoryStore store) {
        DefaultAgentRuntime runtime = new DefaultAgentRuntime();
        runtime.setDefinition(new AgentDefinition());
        runtime.getDefinition().setSystemPrompt("You are a test agent.");
        runtime.getDefinition().setMaxSteps(5);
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

    /** A simple tool that echoes the command back. */
    private static class EchoShellTool implements Tool {
        @Override
        public ToolUi ui() {
            return ToolUi.approvalRequired("执行命令", "desktop", "test shell", 30);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("shell", "Run a shell command",
                    "{\"type\":\"object\",\"properties\":{\"command\":{\"type\":\"string\"}},\"required\":[\"command\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("executed: " + call.arguments().get("command"));
        }
    }

    /** A calc tool that counts executions (for stub lazy-loading assertions). */
    private static class CountingCalcTool implements Tool {
        private int executions = 0;

        int executions() {
            return executions;
        }

        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("计算", "desktop", "test calc", 10);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("calc", "Evaluate a math expression",
                    "{\"type\":\"object\",\"properties\":{\"expression\":{\"type\":\"string\"}},\"required\":[\"expression\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            executions++;
            return ToolResult.ok("result: " + call.arguments().get("expression"));
        }
    }

    /** Scripted model: script items are either ChatResponse (returned) or RuntimeException (thrown). */
    private static class ScriptedModel implements ChatModel {
        private final List<Object> script;
        private final long sleepMillis;
        private int index = 0;
        private int calls = 0;

        ScriptedModel(List<?> script) {
            this(script, 0);
        }

        ScriptedModel(List<?> script, long sleepMillis) {
            this.script = (List<Object>) script;
            this.sleepMillis = sleepMillis;
        }

        int calls() {
            return calls;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            calls++;
            if (sleepMillis > 0) {
                try {
                    Thread.sleep(sleepMillis);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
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
