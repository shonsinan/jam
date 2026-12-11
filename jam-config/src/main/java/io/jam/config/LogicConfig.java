package io.jam.config;

/**
 * Configuration of the agent logic component and its sub components.
 */
public class LogicConfig {

    public boolean enabled = true;
    public String engine = "default";
    public String intent = "rule";
    public String rules = "default";
    public String context = "default";
    public String loop = "default";
    public String scorer = "default";
    public String verifier = "default";
    public String factExtractor = "default";
    public double answerThreshold = 0.5;
    public int maxContextMessages = 24;
    public ExecutionConfig execution = new ExecutionConfig();
}
