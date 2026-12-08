package io.jam.agent;

import io.jam.llm.ModelOptions;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Declarative definition of an agent.
 */
public class AgentDefinition {

    private String name = "default";
    private String systemPrompt = "You are a helpful agent.";
    private ModelOptions model = ModelOptions.mock();
    private Set<String> tools = new LinkedHashSet<>();
    private Set<String> capabilities = new LinkedHashSet<>();
    private int maxSteps = 8;
    /**
     * Controls behaviour when a tool requires approval but no InteractionHandler is available
     * (headless mode). Values: "deny" (default — block execution), "allow" (execute without
     * confirmation).
     */
    private String headlessApprovalPolicy = "deny";
    /** Sandbox security level controlling tool visibility and file-system boundaries. */
    private SandboxLevel sandboxLevel = SandboxLevel.WORKSPACE;
    /** Workspace root directory for WORKSPACE mode. Defaults to the JVM working directory. */
    private String workspaceDir = System.getProperty("user.dir");

    public String getName() {
        return name;
    }

    public AgentDefinition setName(String name) {
        this.name = name;
        return this;
    }

    public String getSystemPrompt() {
        return systemPrompt;
    }

    public AgentDefinition setSystemPrompt(String systemPrompt) {
        this.systemPrompt = systemPrompt;
        return this;
    }

    public ModelOptions getModel() {
        return model;
    }

    public AgentDefinition setModel(ModelOptions model) {
        this.model = model;
        return this;
    }

    public Set<String> getTools() {
        return tools;
    }

    public AgentDefinition setTools(Collection<String> tools) {
        this.tools = tools == null ? new LinkedHashSet<>() : new LinkedHashSet<>(tools);
        return this;
    }

    public Set<String> getCapabilities() {
        return capabilities;
    }

    public AgentDefinition setCapabilities(Collection<String> capabilities) {
        this.capabilities = capabilities == null ? new LinkedHashSet<>() : new LinkedHashSet<>(capabilities);
        return this;
    }

    public int getMaxSteps() {
        return maxSteps;
    }

    public AgentDefinition setMaxSteps(int maxSteps) {
        this.maxSteps = maxSteps;
        return this;
    }

    public String getHeadlessApprovalPolicy() {
        return headlessApprovalPolicy;
    }

    public AgentDefinition setHeadlessApprovalPolicy(String policy) {
        this.headlessApprovalPolicy = policy == null || policy.isBlank() ? "deny" : policy;
        return this;
    }

    public SandboxLevel getSandboxLevel() {
        return sandboxLevel;
    }

    public AgentDefinition setSandboxLevel(SandboxLevel level) {
        this.sandboxLevel = level == null ? SandboxLevel.WORKSPACE : level;
        return this;
    }

    public String getWorkspaceDir() {
        return workspaceDir;
    }

    public AgentDefinition setWorkspaceDir(String dir) {
        this.workspaceDir = dir == null || dir.isBlank()
                ? System.getProperty("user.dir") : dir;
        return this;
    }
}
