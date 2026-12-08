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
    public int maxSteps = 8;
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
    public List<String> capabilities = new ArrayList<>();
}
