package io.jam.config;

import java.util.ArrayList;
import java.util.List;

/**
 * Definition of one agent.
 */
public class AgentDefinitionConfig {

    public String name = "default";
    public String systemPrompt = "You are a helpful agent.";
    /** Default model, always assembled; also the fixed-mode choice. */
    public ModelConfig model = new ModelConfig();
    /** Additional model profiles available to auto routing. */
    public List<ModelConfig> models = new ArrayList<>();
    public ModelRoutingConfig routing = new ModelRoutingConfig();
    public List<String> tools = new ArrayList<>();
    /** Maximum tool side effects granted to each session: read (default), write or irreversible. */
    public String toolPermission = "read";
    public int maxSteps = 8;
    /** Stall detection: exit with "no_progress" after this many identical tool-result steps. 0 disables. */
    public int stallLimit = 2;
    /** Global time budget for one chat run in seconds. 0 (default) means no limit. */
    public int totalTimeoutSeconds = 0;
    /** JSONL trace output file path. Empty (default) disables trace persistence. */
    public String traceFile = "";
    /** Max chars of one tool result in context; longer ones are externalized to memory with a recall pointer. 0 disables. */
    public int toolResultMaxChars = 4000;
    /** Tool stub lazy-loading: tools beyond this count are advertised as stubs, full schema injected on first call. 0 disables. */
    public int toolStubThreshold = 0;
    /**
     * Policy for tools that require approval when no interaction handler is available (headless mode).
     * Values: "deny" (default — block execution), "allow" (execute without confirmation).
     */
    public String headlessApprovalPolicy = "deny";
    /**
     * Sandbox security level: "local" (full access), "workspace" (restricted to workspace dir),
     * "cloud" (no file-system/shell access). Defaults to "workspace".
     */
    public String sandboxLevel = "workspace";
    /** Workspace root directory for workspace sandbox mode. Defaults to JVM working dir. */
    public String workspaceDir = "";
    /** When true, the runtime iterates over Plan steps sequentially instead of purely relying on model function calling. */
    public boolean planDriven = false;
    /** Context refresh interval: rebuild context every N steps (0 disables). */
    public int contextRefreshInterval = 0;
    /** When true, extract semantic facts from each completed conversation. */
    public boolean autoFactExtraction = false;
    public List<String> capabilities = new ArrayList<>();
}
