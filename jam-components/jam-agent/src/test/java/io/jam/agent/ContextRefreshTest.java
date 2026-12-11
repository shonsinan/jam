package io.jam.agent;

import io.jam.common.event.AgentEvent;
import io.jam.common.event.DefaultEventBus;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ToolCall;
import io.jam.logic.LogicEngine;
import io.jam.logic.context.ContextRequest;
import io.jam.logic.context.ManagedContext;
import io.jam.logic.intent.Intent;
import io.jam.logic.intent.IntentResult;
import io.jam.logic.loop.LoopDecision;
import io.jam.logic.loop.LoopState;
import io.jam.logic.rule.TaskContext;
import io.jam.logic.rule.TaskDecision;
import io.jam.logic.score.ScoreRequest;
import io.jam.logic.score.ScoreResult;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the context refresh feature in {@link DefaultAgentRuntime}: when
 * {@code contextRefreshInterval > 0}, the runtime rebuilds context every N steps
 * and publishes a {@code logic.decision} event with stage {@code context_refresh}.
 */
class ContextRefreshTest {

    @Test
    void contextRefreshTriggeredAtInterval() {
        var bus = new DefaultEventBus();
        List<AgentEvent> events = new ArrayList<>();
        bus.subscribe(AgentEvent.ALL, events::add);

        // Model: tool_call → tool_call → text (3 steps; refresh at step 2)
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "echo",
                        "{\"input\":\"hello\"}"))),
                ChatResponse.toolCalls(List.of(new ToolCall("call-2", "echo",
                        "{\"input\":\"world\"}"))),
                ChatResponse.text("done")));
        var runtime = buildRuntime(model, bus);
        runtime.getDefinition().setContextRefreshInterval(2);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("echo something"));

        // Assert: a logic.decision event with stage context_refresh was published
        boolean hasContextRefresh = events.stream()
                .anyMatch(e -> "logic.decision".equals(e.getTopic())
                        && e.getPayload() instanceof Map<?, ?> payload
                        && "context_refresh".equals(payload.get("stage")));
        assertTrue(hasContextRefresh,
                "expected a logic.decision event with stage context_refresh, topics: "
                        + events.stream().map(AgentEvent::getTopic).toList());

        // Assert: finishReason is stop
        assertEquals("stop", response.finishReason(),
                "expected normal stop, got: " + response.finishReason());
    }

    @Test
    void noRefreshWhenIntervalIsZero() {
        var bus = new DefaultEventBus();
        List<AgentEvent> events = new ArrayList<>();
        bus.subscribe(AgentEvent.ALL, events::add);

        // Model: tool_call → text (2 steps)
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "echo",
                        "{\"input\":\"hello\"}"))),
                ChatResponse.text("done")));
        var runtime = buildRuntime(model, bus);
        // contextRefreshInterval defaults to 0
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("echo something"));

        // Assert: NO context_refresh event published
        boolean hasContextRefresh = events.stream()
                .anyMatch(e -> "logic.decision".equals(e.getTopic())
                        && e.getPayload() instanceof Map<?, ?> payload
                        && "context_refresh".equals(payload.get("stage")));
        assertFalse(hasContextRefresh,
                "should NOT publish context_refresh when interval is 0");

        // Assert: finishReason is stop
        assertEquals("stop", response.finishReason(),
                "expected normal stop, got: " + response.finishReason());
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private DefaultAgentRuntime buildRuntime(ChatModel model, DefaultEventBus bus) {
        DefaultAgentRuntime runtime = new DefaultAgentRuntime();
        runtime.setDefinition(new AgentDefinition());
        runtime.getDefinition().setSystemPrompt("You are a test agent.");
        runtime.getDefinition().setMaxSteps(5);
        runtime.setEventBus(bus);

        DefaultToolInvoker invoker = new DefaultToolInvoker();
        invoker.setToolProviders(List.of(new ToolProvider() {
            @Override
            public String name() { return "test"; }

            @Override
            public List<Tool> tools() { return List.of(new EchoTool()); }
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
                        : ActionResult.error(result.error());
            }
        });
        runtime.setReflector(new DefaultReflector());
        runtime.setModels(Map.of("test", model));
        runtime.setRouter(new DefaultAgentRouter());
        runtime.setLogicEngine(new StubLogicEngine());

        return runtime;
    }

    /** A simple echo tool that returns its input as the result (no approval required). */
    private static class EchoTool implements Tool {
        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("Echo", "desktop", "echo tool", 10);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("echo", "Echo input",
                    "{\"type\":\"object\",\"properties\":{\"input\":{\"type\":\"string\"}},"
                            + "\"required\":[\"input\"]}");
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            return ToolResult.ok("echo: " + call.arguments().get("input"));
        }
    }

    /** A stub LogicEngine that allows all tasks, stops on first text answer, and manages
     *  context by returning system + user messages. */
    private static class StubLogicEngine implements LogicEngine {
        @Override
        public String name() { return "stub"; }

        @Override
        public double threshold() { return 0.5; }

        @Override
        public IntentResult classify(String input) {
            return IntentResult.of(Intent.CHITCHAT, 1.0, "stub");
        }

        @Override
        public TaskDecision applyRules(TaskContext context) {
            return TaskDecision.allow(context.maxSteps(), List.of());
        }

        @Override
        public ManagedContext manageContext(ContextRequest request) {
            List<Message> messages = new ArrayList<>();
            messages.add(Message.system(request.systemPrompt()));
            messages.add(Message.user(request.input()));
            return new ManagedContext(messages, 0, false);
        }

        @Override
        public LoopDecision decide(LoopState state) {
            return LoopDecision.stop("done");
        }

        @Override
        public ScoreResult score(ScoreRequest request) {
            return new ScoreResult(1.0, "good", List.of());
        }
    }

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
}
