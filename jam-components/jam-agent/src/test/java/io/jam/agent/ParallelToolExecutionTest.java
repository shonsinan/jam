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
import io.jam.ui.InteractionHandler;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the parallel tool execution feature in {@link DefaultAgentRuntime}. When the model returns
 * multiple tool calls in one response, they are executed in parallel via {@link java.util.concurrent.CompletableFuture}
 * instead of serially.
 */
class ParallelToolExecutionTest {

    @Test
    void multipleToolCallsExecutedInParallel() {
        // Arrange: a delaying tool that sleeps 200ms per call; two calls in parallel should
        // finish in ~200ms, not ~400ms.
        DelayingTool delayTool = new DelayingTool();

        // Warmup: run a trivial chat to amortise JVM cold-start overhead (class loading, JIT)
        // so the timing measurement reflects tool execution, not warmup.
        buildRuntime(new ScriptedModel(List.of(ChatResponse.text("warmup"))),
                List.of(new TaggingTool()))
                .chat(new AgentSession("warmup"), AgentRequest.of("warmup"));

        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(
                        new ToolCall("call-1", "delay", "{\"tag\":\"a\"}"),
                        new ToolCall("call-2", "delay", "{\"tag\":\"b\"}"))),
                ChatResponse.text("both done")));
        var runtime = buildRuntime(model, List.of(delayTool));

        // Act
        long start = System.nanoTime();
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("run two delays"));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        // Assert: parallel execution should be well under the serial 400ms threshold
        assertTrue(elapsedMs < 350,
                "parallel execution should take < 350ms (serial would be 400ms+), got " + elapsedMs);

        boolean hasA = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("delayed:a"));
        boolean hasB = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("delayed:b"));
        assertTrue(hasA, "result for delay:a should appear in messages");
        assertTrue(hasB, "result for delay:b should appear in messages");

        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
    }

    @Test
    void parallelResultsPreserveOrder() {
        // Arrange: a tagging tool that returns its argument; 3 calls with "first", "second", "third"
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(
                        new ToolCall("call-1", "tag", "{\"tag\":\"first\"}"),
                        new ToolCall("call-2", "tag", "{\"tag\":\"second\"}"),
                        new ToolCall("call-3", "tag", "{\"tag\":\"third\"}"))),
                ChatResponse.text("done")));
        var runtime = buildRuntime(model, List.of(new TaggingTool()));

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("tag three things"));

        // Assert: tool result messages appear in the SAME ORDER as the tool calls
        List<String> toolResults = response.messages().stream()
                .filter(m -> m.role() == Role.TOOL)
                .map(Message::content)
                .toList();
        assertEquals(List.of("first", "second", "third"), toolResults,
                "tool results should preserve call order");
        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
    }

    @Test
    void singleToolCallExecutedDirectly() {
        // Arrange: a single tool call (no parallel overhead for single calls)
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(
                        new ToolCall("call-1", "tag", "{\"tag\":\"solo\"}"))),
                ChatResponse.text("single done")));
        var runtime = buildRuntime(model, List.of(new TaggingTool()));

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("tag one thing"));

        // Assert: tool executed and result present
        boolean hasResult = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("solo"));
        assertTrue(hasResult, "single tool result should appear in messages");
        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
    }

    @Test
    void oneToolFailsOthersStillExecute() {
        // Arrange: "good" returns ok, "bad" throws an exception; both called in one response
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(
                        new ToolCall("call-1", "good", "{}"),
                        new ToolCall("call-2", "bad", "{}"))),
                ChatResponse.text("partial")));
        var runtime = buildRuntime(model, List.of(new GoodTool(), new BadTool()));

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("run good and bad"));

        // Assert: the "good" tool's result appears in messages
        boolean hasGood = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("ok from good"));
        assertTrue(hasGood, "good tool result should appear in messages");

        // Assert: an error message for "bad" appears in messages
        boolean hasBadError = response.messages().stream()
                .anyMatch(m -> "bad".equals(m.toolName())
                        && m.content() != null && m.content().contains("ERROR"));
        assertTrue(hasBadError, "bad tool error should appear in messages");

        // Assert: model recovered on next turn
        assertEquals("stop", response.finishReason(),
                "model should recover on next turn, got: " + response.finishReason());
    }

    @Test
    void toolsRequiringApprovalStillWorkInParallel() {
        // Arrange: two tool calls to a tool that requires approval; handler approves all
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(
                        new ToolCall("call-1", "tag", "{\"tag\":\"alpha\"}"),
                        new ToolCall("call-2", "tag", "{\"tag\":\"beta\"}"))),
                ChatResponse.text("approved and done")));
        var runtime = buildRuntime(model, List.of(new ApprovalTagTool()));

        AtomicInteger confirmCount = new AtomicInteger(0);
        InteractionHandler approving = new CountingHandler(confirmCount, true);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("run two approved tags").withInteractionHandler(approving));

        // Assert: confirm was called twice (once per tool)
        assertEquals(2, confirmCount.get(),
                "confirm should have been called once per tool (2 times)");

        // Assert: both results present
        boolean hasAlpha = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("approved:alpha"));
        boolean hasBeta = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("approved:beta"));
        assertTrue(hasAlpha, "result for alpha should appear in messages");
        assertTrue(hasBeta, "result for beta should appear in messages");

        assertEquals("stop", response.finishReason(),
                "expected stop finish, got: " + response.finishReason());
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /**
     * Builds a minimal {@link DefaultAgentRuntime} with the given model and tools.
     */
    private DefaultAgentRuntime buildRuntime(ChatModel model, List<Tool> tools) {
        DefaultAgentRuntime runtime = new DefaultAgentRuntime();
        runtime.setDefinition(new AgentDefinition());
        runtime.getDefinition().setSystemPrompt("You are a test agent.");
        runtime.getDefinition().setMaxSteps(5);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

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

        runtime.setMemoryStore(new InMemoryMemoryStore());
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
                        new ToolContext(context.sessionId(), ctxAttrs, context.toolPermission()));
                return result.success()
                        ? ActionResult.ok(result.content())
                        : ActionResult.error(result.recoveryText());
            }
        });
        runtime.setReflector(new DefaultReflector());
        runtime.setModels(Map.of("test", model));
        runtime.setRouter(new DefaultAgentRouter());

        return runtime;
    }

    // ── tool inner classes ───────────────────────────────────────────────────

    /** A tool that sleeps 200ms before returning, recording start/end timestamps. */
    private static class DelayingTool implements Tool {
        final Map<String, Long> startTimes = new ConcurrentHashMap<>();
        final Map<String, Long> endTimes = new ConcurrentHashMap<>();

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("delay", "Delay tool",
                    "{\"type\":\"object\",\"properties\":{\"tag\":{\"type\":\"string\"}},\"required\":[\"tag\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            String tag = String.valueOf(call.arguments().get("tag"));
            long start = System.nanoTime();
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            long end = System.nanoTime();
            startTimes.put(tag, start);
            endTimes.put(tag, end);
            return ToolResult.ok("delayed:" + tag);
        }
    }

    /** A tool that returns its "tag" argument as the result. */
    private static class TaggingTool implements Tool {
        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("tag", "Tagging tool",
                    "{\"type\":\"object\",\"properties\":{\"tag\":{\"type\":\"string\"}},\"required\":[\"tag\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok(String.valueOf(call.arguments().get("tag")));
        }
    }

    /** A tool that always returns a successful result. */
    private static class GoodTool implements Tool {
        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("good", "Good tool", "{}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("ok from good");
        }
    }

    /** A tool that always throws an exception. */
    private static class BadTool implements Tool {
        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("bad", "Bad tool", "{}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            throw new RuntimeException("bad tool failed");
        }
    }

    /** A tool that requires approval and returns its "tag" argument prefixed with "approved:". */
    private static class ApprovalTagTool implements Tool {
        @Override
        public ToolUi ui() {
            return ToolUi.approvalRequired("Tag", "desktop", "tag tool", 30);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("tag", "Approval tag tool",
                    "{\"type\":\"object\",\"properties\":{\"tag\":{\"type\":\"string\"}},\"required\":[\"tag\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("approved:" + call.arguments().get("tag"));
        }
    }

    // ── support inner classes ────────────────────────────────────────────────

    /** A model that plays back a scripted sequence of responses. */
    private static class ScriptedModel implements ChatModel {
        private final List<ChatResponse> responses;
        private int index = 0;

        ScriptedModel(List<ChatResponse> responses) {
            this.responses = responses;
        }

        @Override
        public ChatResponse chat(ChatRequest request) {
            if (index >= responses.size()) {
                return ChatResponse.text("done");
            }
            return responses.get(index++);
        }
    }

    /** An InteractionHandler that counts confirm calls and returns a fixed answer. */
    private static class CountingHandler implements InteractionHandler {
        private final AtomicInteger counter;
        private final boolean approved;

        CountingHandler(AtomicInteger counter, boolean approved) {
            this.counter = counter;
            this.approved = approved;
        }

        @Override
        public boolean confirm(String title, String message) {
            counter.incrementAndGet();
            return approved;
        }

        @Override
        public String choose(String title, String message, List<String> options) {
            return options.isEmpty() ? null : options.get(0);
        }

        @Override
        public String ask(String title, String message) {
            return "test input";
        }
    }
}
