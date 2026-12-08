package io.jam.tool.builtin;

import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ShellToolTest {

    @Test
    void declaresTriggeredUiFeature() {
        ShellTool tool = new ShellTool();

        assertTrue(tool.ui().requiresActivation());
        assertFalse(tool.ui().defaultActive());
        assertTrue(tool.descriptor().name().equals("shell"));
    }

    @Test
    void runsEchoCommand() {
        ShellTool tool = new ShellTool();

        ToolResult result = tool.call(
                new ToolCall("shell", Map.of("command", "echo jam-shell-test")),
                ToolContext.of("s1"));

        assertTrue(result.success(), () -> "unexpected error: " + result.error());
        assertTrue(result.content().contains("jam-shell-test"));
        assertTrue(result.content().contains("exit=0"));
    }

    @Test
    void rejectsMissingCommand() {
        ShellTool tool = new ShellTool();

        ToolResult result = tool.call(new ToolCall("shell", Map.of()), ToolContext.of("s1"));

        assertFalse(result.success());
        assertTrue(result.error().contains("command"));
    }

    @Test
    void enforcesAllowlistWhenConfigured() {
        System.setProperty("jam.shell.allowlist", "echo");
        try {
            ShellTool tool = new ShellTool();

            ToolResult blocked = tool.call(
                    new ToolCall("shell", Map.of("command", "definitely-not-echo hi")),
                    ToolContext.of("s1"));
            ToolResult allowed = tool.call(
                    new ToolCall("shell", Map.of("command", "echo ok")),
                    ToolContext.of("s1"));

            assertFalse(blocked.success());
            assertTrue(blocked.error().contains("allowlist"));
            assertTrue(allowed.success());
        } finally {
            System.clearProperty("jam.shell.allowlist");
        }
    }
}
