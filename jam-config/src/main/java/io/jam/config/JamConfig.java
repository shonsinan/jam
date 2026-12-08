package io.jam.config;

/**
 * Root configuration object, maps the {@code jam} prefix in YAML.
 */
public class JamConfig {

    public ApplicationConfig application = new ApplicationConfig();
    public ExtensionConfig extension = new ExtensionConfig();
    public AgentConfig agent = new AgentConfig();
    public CapabilityConfig capability = new CapabilityConfig();
    public LogicConfig logic = new LogicConfig();
    public MemoryConfig memory = new MemoryConfig();
    public MonitorConfig monitor = new MonitorConfig();
    public UiConfig ui = new UiConfig();
}
