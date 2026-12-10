package io.jam.tool.builtin;

import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Runs a local shell command and returns its exit code, stdout and stderr.
 *
 * <p>The tool is a trigger feature: it only becomes visible to the model after the user activates
 * it for the current turn. It runs with the privileges of the host process; configure
 * {@code -Djam.shell.timeout-seconds}, {@code -Djam.shell.max-output-bytes} and
 * {@code -Djam.shell.allowlist} (comma separated first tokens) to constrain it.
 *
 * <p>Sandbox support: when the {@code ToolContext} attribute {@code sandbox.level} is
 * {@code "workspace"}, the working directory is forced to the {@code sandbox.workspaceDir}
 * attribute and commands that attempt path traversal outside the workspace are blocked.
 * When {@code sandbox.level} is {@code "cloud"}, the tool is hidden entirely by the runtime.
 */
public class ShellTool implements Tool {

    private static final Logger LOG = LoggerFactory.getLogger(ShellTool.class);

    private static final String PARAMETERS = """
            {"type":"object","properties":{"command":{"type":"string","description":"shell command to run"},"cwd":{"type":"string","description":"working directory, default current directory","default":""},"timeoutSeconds":{"type":"integer","description":"timeout in seconds, default 30","default":30},"idempotencyKey":{"type":"string","description":"optional deduplication key for retries"}},"required":["command"]}
            """;

    private final int defaultTimeoutSeconds;
    private final int maxOutputBytes;
    private final List<String> allowlist;

    public ShellTool() {
        this.defaultTimeoutSeconds = intProperty("jam.shell.timeout-seconds", 30);
        this.maxOutputBytes = intProperty("jam.shell.max-output-bytes", 64 * 1024);
        String configured = System.getProperty("jam.shell.allowlist");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("JAM_SHELL_ALLOWLIST");
        }
        this.allowlist = configured == null || configured.isBlank()
                ? List.of()
                : Arrays.stream(configured.split(",")).map(String::trim)
                        .filter(value -> !value.isEmpty()).toList();
    }

    @Override
    public ToolUi ui() {
        return ToolUi.approvalRequired("执行命令", "desktop",
                "开启后，每次执行命令前需要确认授权（请谨慎授权）", 30);
    }

    @Override
    public ToolDescriptor descriptor() {
        return ToolDescriptor.of("shell",
                "Run a local shell command and return exit code, stdout and stderr. "
                        + "Use it for filesystem inspection, builds, tests and scripts. "
                        + "Always explain the command before running a destructive one.",
                PARAMETERS, ToolPermission.IRREVERSIBLE, true);
    }

    @Override
    public ToolResult call(ToolCall call, ToolContext context) {
        Object command = call.arguments().get("command");
        if (command == null || command.toString().isBlank()) {
            return ToolResult.error("Missing argument: command");
        }
        String text = command.toString().trim();
        if (!allowed(text)) {
            return ToolResult.error("Command is not in the allowlist: " + firstToken(text));
        }

        // Sandbox: determine working directory and check path traversal
        String sandboxLevel = strAttr(context, "sandbox.level");
        String sandboxDir = strAttr(context, "sandbox.workspaceDir");
        File directory;
        if ("workspace".equalsIgnoreCase(sandboxLevel) && sandboxDir != null && !sandboxDir.isBlank()) {
            LOG.info("shell sandbox=workspace workspaceDir={} command='{}'", sandboxDir, text);
            File workspaceRoot = new File(sandboxDir).getAbsoluteFile();
            if (!workspaceRoot.isDirectory()) {
                return ToolResult.error("Workspace directory does not exist: " + sandboxDir);
            }
            // Force cwd to workspace; ignore user-provided cwd for safety
            directory = workspaceRoot;
            // Check for path traversal in the command itself
            String traversalCheck = checkPathTraversal(text, workspaceRoot);
            if (traversalCheck != null) {
                LOG.warn("shell path traversal blocked: {} command='{}'", traversalCheck, text);
                return ToolResult.error("Blocked by workspace sandbox: " + traversalCheck);
            }
            LOG.info("shell workspace sandbox passed, cwd={}", directory.getAbsolutePath());
        } else {
            LOG.info("shell sandbox={} (no path restrictions)", sandboxLevel == null ? "none" : sandboxLevel);
            directory = new File(System.getProperty("user.dir"));
            Object cwd = call.arguments().get("cwd");
            if (cwd != null && !cwd.toString().isBlank()) {
                directory = new File(cwd.toString());
                if (!directory.isDirectory()) {
                    return ToolResult.error("Working directory does not exist: " + cwd);
                }
            }
        }
        int timeout = Math.max(1, Math.min(300,
                parseInt(call.arguments().get("timeoutSeconds"), defaultTimeoutSeconds)));
        List<String> commandLine = shellCommand(text);
        Process process = null;
        try {
            process = new ProcessBuilder(commandLine)
                    .directory(directory)
                    .redirectErrorStream(false)
                    .start();
            process.getOutputStream().close();
            Process running = process;
            CompletableFuture<String> stdout = CompletableFuture.supplyAsync(
                    () -> readLimited(running.getInputStream()));
            CompletableFuture<String> stderr = CompletableFuture.supplyAsync(
                    () -> readLimited(running.getErrorStream()));
            boolean finished = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                process.waitFor(2, TimeUnit.SECONDS);
                return ToolResult.error("Command timed out after " + timeout + "s: " + text);
            }
            int exitCode = process.exitValue();
            return ToolResult.ok(format(exitCode, stdout.join(), stderr.join()));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ToolResult.error("Command interrupted: " + text);
        } catch (Exception e) {
            return ToolResult.error("Command failed: " + e.getMessage());
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private List<String> shellCommand(String command) {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            return List.of("cmd.exe", "/c", command);
        }
        return List.of("/bin/sh", "-c", command);
    }

    private String readLimited(InputStream input) {
        try (InputStream stream = input; ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[8192];
            int total = 0;
            int read;
            while ((read = stream.read(chunk)) != -1) {
                int keep = Math.max(0, Math.min(read, maxOutputBytes - total));
                if (keep > 0) {
                    buffer.write(chunk, 0, keep);
                    total += keep;
                }
                if (total >= maxOutputBytes) {
                    buffer.write("\n...(truncated)".getBytes(StandardCharsets.UTF_8));
                    break;
                }
            }
            return buffer.toString(StandardCharsets.UTF_8);
        } catch (Exception e) {
            return "";
        }
    }

    private String format(int exitCode, String stdout, String stderr) {
        StringBuilder output = new StringBuilder("exit=").append(exitCode);
        if (!stdout.isBlank()) {
            output.append("\nstdout:\n").append(stdout.stripTrailing());
        }
        if (!stderr.isBlank()) {
            output.append("\nstderr:\n").append(stderr.stripTrailing());
        }
        return output.toString();
    }

    private boolean allowed(String command) {
        if (allowlist.isEmpty()) {
            return true;
        }
        return allowlist.contains(firstToken(command));
    }

    private String firstToken(String command) {
        String[] parts = command.trim().split("\\s+");
        return parts.length == 0 ? "" : parts[0];
    }

    private String strAttr(ToolContext context, String key) {
        Object value = context.attributes().get(key);
        return value == null ? null : value.toString();
    }

    /**
     * Detects path-traversal attempts that escape the workspace root.
     * Returns a human-readable reason if blocked, null if the command is safe.
     */
    private String checkPathTraversal(String command, File workspaceRoot) {
        String rootPath = workspaceRoot.getAbsolutePath();
        // Common patterns that try to escape: ../..  , absolute paths outside workspace
        String lower = command.toLowerCase();
        // Block absolute paths that are outside the workspace
        if (lower.matches(".*\\b(/[a-z]:\\\\[^\\s]*|[a-z]:\\\\[^\\s]*).*")) {
            // Extract the absolute path and check if it's within the workspace
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("([a-zA-Z]:\\\\[^\\s]*|/[^\\s]+)").matcher(command);
            while (m.find()) {
                File target = new File(m.group(1)).getAbsoluteFile();
                if (!target.toPath().startsWith(workspaceRoot.toPath())) {
                    return "command references path outside workspace: " + m.group(1);
                }
            }
        }
        // Block ../ patterns that would resolve outside the workspace
        if (command.contains("..")) {
            // Check if ".." sequences escape the workspace when resolved from workspace root
            String resolved = new File(workspaceRoot, command).getAbsolutePath();
            File resolvedFile = new File(resolved);
            if (!resolvedFile.toPath().startsWith(workspaceRoot.toPath())) {
                return "command contains '..' that escapes the workspace directory";
            }
        }
        // Block cd to paths outside workspace
        if (lower.startsWith("cd ") || lower.contains(" cd ")) {
            java.util.regex.Matcher cdM = java.util.regex.Pattern
                    .compile("cd\\s+(.+)").matcher(command);
            if (cdM.find()) {
                String cdPath = cdM.group(1).trim().split("\\s")[0];
                File target = new File(workspaceRoot, cdPath).getAbsoluteFile();
                if (!target.toPath().startsWith(workspaceRoot.toPath())) {
                    return "cd target is outside workspace: " + cdPath;
                }
            }
        }
        return null;
    }

    private int parseInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value != null) {
            try {
                return Integer.parseInt(value.toString());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private static int intProperty(String key, int fallback) {
        String value = System.getProperty(key);
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
