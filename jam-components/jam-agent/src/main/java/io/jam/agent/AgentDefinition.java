package io.jam.agent;

import io.jam.llm.ModelOptions;
import io.jam.tool.ToolPermission;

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
    /** Maximum tool side effects granted to a session; secure default is read-only. */
    private ToolPermission toolPermission = ToolPermission.READ;
    private Set<String> capabilities = new LinkedHashSet<>();
    private int maxSteps = 8;
    /**
     * Stall detection: exit the loop with finishReason "no_progress" when the last
     * stallLimit consecutive steps produced identical tool results. 0 disables.
     */
    private int stallLimit = 2;
    /**
     * Global time budget for one chat run, in seconds. 0 (default) means no limit.
     * When the budget is exhausted the loop exits with finishReason "timeout_budget".
     */
    private int totalTimeoutSeconds = 0;
    /**
     * Max characters of a single tool result fed back into the context. Longer results are
     * truncated, the full text is externalized into the memory store, and a recall pointer
     * is appended. 0 disables externalization. Default 4000.
     */
    private int toolResultMaxChars = 4000;
    /**
     * Tool stub lazy-loading threshold (ch05): when the number of enabled tools exceeds
     * this value, tools beyond the threshold are advertised as stubs (name + short
     * description + empty schema) to keep the static prefix small; the full schema is
     * injected into the tail of the history on first call. 0 disables. Default 0.
     */
    private int toolStubThreshold = 0;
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
    /** When true, the runtime iterates over Plan steps sequentially. */
    private boolean planDriven = false;
    /** Context refresh interval: rebuild context every N steps (0 disables). */
    private int contextRefreshInterval = 0;
    /** When true, extract semantic facts from each completed conversation. */
    private boolean autoFactExtraction = false;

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

    public ToolPermission getToolPermission() {
        return toolPermission;
    }

    public AgentDefinition setToolPermission(ToolPermission permission) {
        this.toolPermission = permission == null ? ToolPermission.READ : permission;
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

    public int getStallLimit() {
        return stallLimit;
    }

    public AgentDefinition setStallLimit(int stallLimit) {
        this.stallLimit = Math.max(0, stallLimit);
        return this;
    }

    public int getTotalTimeoutSeconds() {
        return totalTimeoutSeconds;
    }

    public AgentDefinition setTotalTimeoutSeconds(int seconds) {
        this.totalTimeoutSeconds = Math.max(0, seconds);
        return this;
    }

    public int getToolResultMaxChars() {
        return toolResultMaxChars;
    }

    public AgentDefinition setToolResultMaxChars(int maxChars) {
        this.toolResultMaxChars = Math.max(0, maxChars);
        return this;
    }

    public int getToolStubThreshold() {
        return toolStubThreshold;
    }

    public AgentDefinition setToolStubThreshold(int threshold) {
        this.toolStubThreshold = Math.max(0, threshold);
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

    public boolean isPlanDriven() {
        return planDriven;
    }

    public AgentDefinition setPlanDriven(boolean planDriven) {
        this.planDriven = planDriven;
        return this;
    }

    public int getContextRefreshInterval() {
        return contextRefreshInterval;
    }

    public AgentDefinition setContextRefreshInterval(int interval) {
        this.contextRefreshInterval = Math.max(0, interval);
        return this;
    }

    public boolean isAutoFactExtraction() {
        return autoFactExtraction;
    }

    public AgentDefinition setAutoFactExtraction(boolean enabled) {
        this.autoFactExtraction = enabled;
        return this;
    }
}
