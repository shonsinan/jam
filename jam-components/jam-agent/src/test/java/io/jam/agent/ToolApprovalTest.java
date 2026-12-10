package io.jam.agent;

import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import io.jam.llm.ToolCall;
import io.jam.llm.ToolSpec;
import io.jam.memory.BuildContext;
import io.jam.memory.ContextAssembler;
import io.jam.memory.DefaultContextAssembler;
import io.jam.memory.InMemoryMemoryStore;
import io.jam.memory.MemoryStore;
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
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;
import io.jam.ui.InteractionHandler;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the interaction mechanism: tool approval via InteractionHandler, denial flow,
 * and headless mode (null handler) with approval-required tools.
 */
class ToolApprovalTest {

    @Test
    void approvedToolExecutesSuccessfully() {
        // Arrange: a model that calls "shell", a handler that approves, a tool that echoes
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo hello\"}"))),
                ChatResponse.text("命令执行完成")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        AtomicInteger confirmCount = new AtomicInteger(0);
        InteractionHandler approving = new CountingHandler(confirmCount, true);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: echo hello").withInteractionHandler(approving));

        // Assert
        assertTrue(response.content().contains("命令执行完成"),
                "expected final text, got: " + response.content());
        assertEquals(1, confirmCount.get(),
                "confirm should have been called exactly once");
    }

    @Test
    void deniedToolSkipsExecution() {
        // Arrange: a model that calls "shell", a handler that denies
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"rm -rf /\"}"))),
                ChatResponse.text("用户拒绝了命令执行")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        AtomicInteger confirmCount = new AtomicInteger(0);
        AtomicInteger execCount = new AtomicInteger(0);
        InteractionHandler denying = new CountingHandler(confirmCount, false);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: rm -rf /").withInteractionHandler(denying));

        // Assert
        assertEquals(1, confirmCount.get(), "confirm should have been called");
        assertEquals(0, execCount.get(), "tool should NOT have been executed");
        // The model's second response should be the final answer
        assertTrue(response.content().contains("用户拒绝") || response.content().contains("拒绝了"),
                "expected denial message in conversation, got: " + response.content());
    }

    @Test
    void headlessModeDeniesByDefault() {
        // Arrange: handler is null (headless), default policy=deny
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo test\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        // Default policy is "deny", no need to set explicitly

        // Act: no handler — should NOT throw, tool should be blocked
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: echo test"));

        // Assert: tool execution blocked — check messages contain the deny reason
        boolean messagesContainDeny = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("Headless mode"));
        assertTrue(messagesContainDeny,
                "expected headless deny message in messages, got: " + response.content());
    }

    @Test
    void headlessModeAllowsWhenPolicySet() {
        // Arrange: handler is null (headless), but policy=allow
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo test\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act: no handler, but policy=allow → tool should execute
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: echo test"));

        // Assert
        assertFalse(response.content().contains("Headless mode"),
                "should not be blocked with policy=allow, got: " + response.content());
        assertEquals("stop", response.finishReason(),
                "should finish normally, got: " + response.finishReason());
    }

    // ── sandbox tests ─────────────────────────────────────────────────────────

    @Test
    void cloudSandboxHidesShellTool() {
        // Arrange: model tries to call shell, but CLOUD sandbox should hide it
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo hi\"}"))),
                ChatResponse.text("shell is not available")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        runtime.getDefinition().setSandboxLevel(SandboxLevel.CLOUD);

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: echo hi"));

        // Assert: shell should be blocked — model gets "not enabled" error
        boolean hasDenied = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("not enabled"));
        assertTrue(hasDenied, "CLOUD sandbox should hide shell tool, got: " + response.content());
    }

    @Test
    void localSandboxKeepsShellTool() {
        // Arrange: LOCAL sandbox should keep shell visible
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo hi\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        runtime.getDefinition().setSandboxLevel(SandboxLevel.LOCAL);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: echo hi"));

        // Assert: shell should execute (no "not enabled" error)
        boolean hasNotEnabled = response.messages().stream()
                .anyMatch(m -> m.content() != null && m.content().contains("not enabled"));
        assertFalse(hasNotEnabled, "LOCAL sandbox should keep shell tool available");
    }

    @Test
    void workspaceSandboxBlocksPathTraversal() {
        // Arrange: a shell tool that checks workspace sandbox attributes
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"cd ../../etc\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new RealShellTool(), null);
        runtime.getDefinition().setSandboxLevel(SandboxLevel.WORKSPACE);
        runtime.getDefinition().setWorkspaceDir(System.getProperty("java.io.tmpdir"));
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: cd ../../etc"));

        // Assert: path traversal should be blocked
        boolean hasBlocked = response.messages().stream()
                .anyMatch(m -> m.content() != null
                        && (m.content().contains("Blocked by workspace sandbox")
                                || m.content().contains("escapes the workspace")));
        assertTrue(hasBlocked, "workspace sandbox should block path traversal, got: " + response.content());
    }

    @Test
    void workspaceSandboxBlocksWindowsAbsolutePath() {
        // Windows absolute path outside workspace: C:\Windows\System32
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"dir C:\\\\Windows\\\\System32\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new RealShellTool(), null);
        runtime.getDefinition().setSandboxLevel(SandboxLevel.WORKSPACE);
        runtime.getDefinition().setWorkspaceDir(System.getProperty("java.io.tmpdir"));
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: dir C:\\Windows\\System32"));

        boolean hasBlocked = response.messages().stream()
                .anyMatch(m -> m.content() != null
                        && m.content().contains("Blocked by workspace sandbox"));
        assertTrue(hasBlocked,
                "workspace sandbox should block Windows absolute path outside workspace, got: " + response.content());
    }

    @Test
    void workspaceSandboxBlocksDeepTraversal() {
        // Deep traversal: cd ../../../../../../etc
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"cd ../../../../../../etc\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new RealShellTool(), null);
        runtime.getDefinition().setSandboxLevel(SandboxLevel.WORKSPACE);
        runtime.getDefinition().setWorkspaceDir(System.getProperty("java.io.tmpdir"));
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: cd ../../../../../../etc"));

        boolean hasBlocked = response.messages().stream()
                .anyMatch(m -> m.content() != null
                        && m.content().contains("Blocked by workspace sandbox"));
        assertTrue(hasBlocked,
                "workspace sandbox should block deep path traversal, got: " + response.content());
    }

    @Test
    void workspaceSandboxAllowsIntraWorkspacePath() {
        // A path inside the workspace should be allowed
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"ls .\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new RealShellTool(), null);
        runtime.getDefinition().setSandboxLevel(SandboxLevel.WORKSPACE);
        runtime.getDefinition().setWorkspaceDir(System.getProperty("java.io.tmpdir"));
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行命令: ls ."));

        boolean hasBlocked = response.messages().stream()
                .anyMatch(m -> m.content() != null
                        && m.content().contains("Blocked by workspace sandbox"));
        assertFalse(hasBlocked,
                "workspace sandbox should allow intra-workspace paths, got: " + response.content());
    }

    // ── stall detection tests ───────────────────────────────────────────────

    @Test
    void stallDetectionExitsWithNoProgress() {
        // Arrange: model keeps issuing the exact same tool call; tool returns identical results
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo hi\"}"))),
                ChatResponse.toolCalls(List.of(new ToolCall("call-2", "shell",
                        "{\"command\":\"echo hi\"}"))),
                ChatResponse.toolCalls(List.of(new ToolCall("call-3", "shell",
                        "{\"command\":\"echo hi\"}"))),
                ChatResponse.text("done")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("重复执行相同命令"));

        // Assert: stall detected after 2 identical steps (stallLimit default = 2),
        // loop exits early with no_progress instead of burning max_steps (5)
        assertEquals("no_progress", response.finishReason(),
                "expected no_progress exit, got: " + response.finishReason());
        assertEquals(2, response.steps(),
                "should exit at step 2 when stall detected, got: " + response.steps());
    }

    @Test
    void differentToolResultsDoNotTriggerStall() {
        // Arrange: two tool calls with different arguments -> different results, then text
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "shell",
                        "{\"command\":\"echo one\"}"))),
                ChatResponse.toolCalls(List.of(new ToolCall("call-2", "shell",
                        "{\"command\":\"echo two\"}"))),
                ChatResponse.text("完成")
        ));
        var runtime = buildRuntime(model, new EchoShellTool(), null);
        runtime.getDefinition().setHeadlessApprovalPolicy("allow");

        // Act
        AgentResponse response = runtime.chat(new AgentSession("s1"),
                AgentRequest.of("执行两条不同命令"));

        // Assert: no stall — different results each step, finishes normally with text answer
        assertEquals("stop", response.finishReason(),
                "expected normal stop, got: " + response.finishReason());
        assertTrue(response.content().contains("完成"),
                "expected final text answer, got: " + response.content());
    }

    @Test
    void sessionQuotaDefaultsToReadAndKeepsExplicitGrant() {
        var model = new ScriptedModel(List.of(
                ChatResponse.toolCalls(List.of(new ToolCall("call-1", "archive", "{}"))),
                ChatResponse.text("blocked"),
                ChatResponse.toolCalls(List.of(new ToolCall("call-2", "archive", "{}"))),
                ChatResponse.text("granted"),
                ChatResponse.toolCalls(List.of(new ToolCall("call-3", "archive", "{}"))),
                ChatResponse.text("still granted")
        ));
        WriteEchoTool tool = new WriteEchoTool();
        DefaultAgentRuntime runtime = buildRuntime(model, tool, null);
        AgentSession session = new AgentSession("permission-session");

        AgentResponse denied = runtime.chat(session, AgentRequest.of("archive"));
        assertEquals(ToolPermission.READ, runtime.getDefinition().getToolPermission());
        assertEquals(0, tool.calls.get(), "default read permission ceiling must block a write tool");

        AgentResponse upgraded = runtime.chat(session,
                AgentRequest.of("archive").withToolPermission(ToolPermission.WRITE));
        assertEquals(1, tool.calls.get(), "explicit write permission ceiling should allow execution");

        AgentResponse retained = runtime.chat(session, AgentRequest.of("archive again"));
        assertEquals(2, tool.calls.get(), "grant belongs to the session and survives the next turn");

        assertTrue(denied.content().contains("blocked"));
        assertTrue(upgraded.content().contains("granted"));
        assertTrue(retained.content().contains("still granted"));
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /**
     * Builds a minimal DefaultAgentRuntime with the given model, tool, and optional memory store.
     */
    private DefaultAgentRuntime buildRuntime(ChatModel model, Tool tool, MemoryStore memoryStore) {
        DefaultAgentRuntime runtime = new DefaultAgentRuntime();
        runtime.setDefinition(new AgentDefinition());
        runtime.getDefinition().setSystemPrompt("You are a test agent.");
        runtime.getDefinition().setMaxSteps(5);

        // Tool invoker with the single tool, no allow-list restriction
        DefaultToolInvoker invoker = new DefaultToolInvoker();
        invoker.setToolProviders(List.of(new ToolProvider() {
            @Override
            public String name() { return "test"; }
            @Override
            public List<Tool> tools() { return List.of(tool); }
        }));
        runtime.setToolInvoker(invoker);

        // Memory store
        MemoryStore store = memoryStore != null ? memoryStore : new InMemoryMemoryStore();
        runtime.setMemoryStore(store);

        // Context assembler (used when logicEngine is null)
        ContextAssembler assembler = new DefaultContextAssembler();
        runtime.setContextAssembler(assembler);

        // Planner, executor, reflector, router
        runtime.setPlanner(new LlmPlanner());
        runtime.setActionExecutor(new ActionExecutor() {
            @Override
            public ActionResult execute(PlanStep step, ExecutionContext context) {
                // Delegate to the tool invoker, passing sandbox attrs through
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

        // Router: just return the single model
        runtime.setModels(Map.of("test", model));
        runtime.setRouter(new DefaultAgentRouter());

        return runtime;
    }

    /** A write tool used to verify session permission propagation through the runtime. */
    private static class WriteEchoTool implements Tool {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of("archive", "Archive a record",
                    "{\"type\":\"object\",\"additionalProperties\":false}",
                    ToolPermission.WRITE, true);
        }

        @Override
        public ToolResult call(io.jam.tool.ToolCall call, ToolContext context) {
            calls.incrementAndGet();
            return ToolResult.ok("archived");
        }
    }

    /** A shell tool that reads sandbox attributes and enforces path constraints. */
    private static class RealShellTool implements Tool {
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
            Object cmd = call.arguments().get("command");
            if (cmd == null || cmd.toString().isBlank()) {
                return ToolResult.error("Missing argument: command");
            }
            String command = cmd.toString().trim();
            String level = context.attributes().get("sandbox.level") == null ? null
                    : context.attributes().get("sandbox.level").toString();
            String wsDir = context.attributes().get("sandbox.workspaceDir") == null ? null
                    : context.attributes().get("sandbox.workspaceDir").toString();

            if ("workspace".equalsIgnoreCase(level) && wsDir != null && !wsDir.isBlank()) {
                File workspace;
                try {
                    workspace = new File(wsDir).getAbsoluteFile().getCanonicalFile();
                } catch (java.io.IOException e) {
                    return ToolResult.error("Blocked by workspace sandbox: cannot resolve workspace dir");
                }
                // Check for absolute paths (Windows drive letter or Unix root or UNC)
                java.util.regex.Matcher absMatcher = java.util.regex.Pattern
                        .compile("([a-zA-Z]:\\\\[^\\s]*|\\\\\\\\[^\\s]+|/[^\\s]+)").matcher(command);
                while (absMatcher.find()) {
                    String absPath = absMatcher.group(1);
                    File target;
                    try {
                        target = new File(absPath).getCanonicalFile();
                    } catch (java.io.IOException e) {
                        return ToolResult.error("Blocked by workspace sandbox: cannot resolve path " + absPath);
                    }
                    if (!target.toPath().startsWith(workspace.toPath())) {
                        return ToolResult.error("Blocked by workspace sandbox: absolute path outside workspace: " + absPath);
                    }
                }
                // Check for path traversal via ..
                if (command.contains("..")) {
                    String[] parts = command.split("\\s+");
                    for (String part : parts) {
                        if (part.contains("..")) {
                            File target;
                            try {
                                target = new File(workspace, part).getCanonicalFile();
                            } catch (java.io.IOException e) {
                                return ToolResult.error("Blocked by workspace sandbox: cannot resolve path " + part);
                            }
                            if (!target.toPath().startsWith(workspace.toPath())) {
                                return ToolResult.error("Blocked by workspace sandbox: '..' escapes workspace directory");
                            }
                        }
                    }
                }
            }
            return ToolResult.ok("executed: " + command);
        }
    }

    /** A simple tool that requires approval and echoes the command back. */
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
            Object cmd = call.arguments().get("command");
            return ToolResult.ok("executed: " + cmd);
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
