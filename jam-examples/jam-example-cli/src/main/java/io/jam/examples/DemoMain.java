package io.jam.examples;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.agent.AgentResponse;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.JamBootstrap;
import io.jam.capability.loader.LoadedCapability;
import io.jam.config.ConfigLoader;
import io.jam.config.JamConfig;

import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Offline demo entry point. Runs a full plan -> tool call -> answer loop with the mock model and
 * exercises the private capability host.
 */
public final class DemoMain {

    private DemoMain() {
    }

    public static void main(String[] args) {
        Map<String, String> options = parse(args);
        if (options.containsKey("help")) {
            printUsage();
            return;
        }
        JamConfig config = loadConfig(options);
        applyOverrides(config, options);

        try (JamApplication application = JamBootstrap.start(config)) {
            List<String> capabilities = application.capabilities().stream()
                    .map(LoadedCapability::manifest)
                    .map(manifest -> manifest.id)
                    .toList();
            List<String> components = application.components().stream()
                    .map(component -> component.id() + "[" + component.layer() + "]")
                    .toList();
            System.out.println("[jam] components loaded: " + components);
            System.out.println("[jam] capabilities loaded: " + capabilities);

            if (options.containsKey("action")) {
                invokeAction(application, options);
                return;
            }
            String sessionId = options.getOrDefault("session", "default");
            String userId = options.getOrDefault("user", "");
            String prompt = options.getOrDefault("prompt", "你好，介绍一下你自己");
            AgentResponse response = application.chat(sessionId, prompt, List.of(), userId);
            System.out.println("[jam] Q: " + prompt);
            System.out.println("[jam] A: " + response.content());
            System.out.println("[jam] steps=" + response.steps() + ", finishReason="
                    + response.finishReason());

            if (application.ui() != null) {
                System.out.println("[jam] UI '" + application.ui().name()
                        + "' is running. Press Ctrl+C to stop.");
                Thread.currentThread().join();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static JamConfig loadConfig(Map<String, String> options) {
        String path = options.get("config");
        if (path != null) {
            return ConfigLoader.load(Paths.get(path));
        }
        return ConfigLoader.loadFromClasspath("application.yaml");
    }

    private static void applyOverrides(JamConfig config, Map<String, String> options) {
        String mode = options.get("capability-mode");
        if (mode != null) {
            config.capability.mode = mode;
        }
        String whitelist = options.get("capability-whitelist");
        if (whitelist != null) {
            if ("none".equalsIgnoreCase(whitelist) || whitelist.isBlank()) {
                config.capability.whitelist.clear();
            } else {
                config.capability.whitelist = Arrays.stream(whitelist.split(","))
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .toList();
            }
        }
        String ui = options.get("ui");
        if (ui != null) {
            config.ui.type = ui;
        }
        String uiPort = options.get("ui-port");
        if (uiPort != null) {
            config.ui.port = Integer.parseInt(uiPort);
        }
        String logic = options.get("logic");
        if (logic != null) {
            config.logic.enabled = Boolean.parseBoolean(logic);
        }
    }

    private static void invokeAction(JamApplication application, Map<String, String> options) {
        String spec = options.get("action");
        String[] parts = spec.split(":", 2);
        if (parts.length != 2) {
            System.out.println("[jam] --action must be <capabilityId>:<actionName>");
            return;
        }
        Map<String, Object> arguments = parseArguments(options.get("action-args"));
        try {
            Object result = application.invokeCapabilityAction(parts[0], parts[1], arguments);
            System.out.println("[jam] action " + spec + " -> " + result);
        } catch (RuntimeException e) {
            System.out.println("[jam] action " + spec + " failed: " + e.getMessage());
        }
    }

    private static Map<String, Object> parseArguments(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return new ObjectMapper().readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            System.out.println("[jam] failed to parse --action-args: " + e.getMessage());
            return Map.of();
        }
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> options = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                continue;
            }
            String key = arg.substring(2);
            if ("help".equals(key)) {
                options.put(key, "true");
                continue;
            }
            if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                options.put(key, args[++i]);
            } else {
                options.put(key, "true");
            }
        }
        return options;
    }

    private static void printUsage() {
        System.out.println("""
                Jam Agent demo
                  --prompt <text>                 prompt to send to the agent
                  --session <id>                  session id (default: default)
                  --user <id>                     user id for per-user memory isolation (default: shared)
                  --config <path>                 YAML config file (default: classpath application.yaml)
                  --action <capability:action>    invoke a private capability action
                  --action-args <json>            JSON arguments for the action
                  --capability-mode <STRICT|PERMISSIVE>
                  --capability-whitelist <a,b|none>
                  --ui <none|html|desktop>        start a management UI (default: configured value)
                  --ui-port <port>                HTML UI port
                  --logic <true|false>            enable or disable the logic component
                  --help
                """);
    }
}
