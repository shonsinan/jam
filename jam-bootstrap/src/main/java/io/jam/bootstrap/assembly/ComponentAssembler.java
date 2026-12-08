package io.jam.bootstrap.assembly;

import io.jam.agent.AgentDefinition;
import io.jam.agent.SandboxLevel;
import io.jam.agent.AgentRuntime;
import io.jam.agent.AgentSession;
import io.jam.agent.DefaultAgentRuntime;
import io.jam.bootstrap.JamApplication;
import io.jam.bootstrap.component.ComponentInfo;
import io.jam.bootstrap.component.ComponentInventory;
import io.jam.bootstrap.component.RecordingAuditSink;
import io.jam.bootstrap.control.CapabilityHost;
import io.jam.bootstrap.control.DefaultAgentControl;
import io.jam.bootstrap.lifecycle.LifecycleManager;
import io.jam.bootstrap.loader.PluginClassLoader;
import io.jam.bootstrap.loader.PluginScanner;
import io.jam.bootstrap.tool.ToolRegistry;
import io.jam.bootstrap.ui.JamUiContext;
import io.jam.bootstrap.ui.UiFeatureCatalog;
import io.jam.capability.loader.CapabilityLoader;
import io.jam.capability.loader.WhitelistPolicy;
import io.jam.common.event.DefaultEventBus;
import io.jam.common.event.EventBus;
import io.jam.common.extension.ExtensionLoader;
import io.jam.config.AgentDefinitionConfig;
import io.jam.config.ConfigValidator;
import io.jam.config.ExecutionConfig;
import io.jam.config.JamConfig;
import io.jam.config.MemoryConfig;
import io.jam.config.ModelConfig;
import io.jam.llm.ChatModel;
import io.jam.llm.LlmProvider;
import io.jam.llm.ModelOptions;
import io.jam.llm.ModelProfile;
import io.jam.logic.LogicEngine;
import io.jam.logic.context.ContextManager;
import io.jam.logic.execution.DefaultExecutionPolicy;
import io.jam.logic.execution.VoteAnswerSelector;
import io.jam.logic.intent.IntentClassifier;
import io.jam.logic.loop.LoopController;
import io.jam.logic.rule.TaskRuleEngine;
import io.jam.logic.score.AnswerScorer;
import io.jam.logic.verify.Verifier;
import io.jam.memory.ContextAssembler;
import io.jam.memory.MemoryStore;
import io.jam.monitor.audit.AuditSink;
import io.jam.monitor.metrics.MetricsCollector;
import io.jam.monitor.trace.Tracer;
import io.jam.orchestrator.execute.ActionExecutor;
import io.jam.orchestrator.plan.Planner;
import io.jam.orchestrator.reflect.Reflector;
import io.jam.orchestrator.route.AgentRouter;
import io.jam.tool.DefaultToolInvoker;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolInvoker;
import io.jam.tool.builtin.BuiltinToolProvider;
import io.jam.tool.builtin.MemoryToolProvider;
import io.jam.tool.mcp.McpToolProvider;
import io.jam.tool.skill.SkillToolProvider;
import io.jam.ui.UiOptions;
import io.jam.ui.UiProvider;
import io.jam.ui.UiFeature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wires configuration to replaceable extensions: configuration is validated, every component is
 * selected through the SPI loader, plugins are discovered, capabilities loaded and the agent
 * runtime assembled. Every wired component is recorded in a {@link ComponentInventory} so the
 * kernel can report what it loaded and the management UI can render the available features.
 */
public class ComponentAssembler {

    private static final Logger LOG = LoggerFactory.getLogger(ComponentAssembler.class);

    public JamApplication assemble(JamConfig config) {
        ConfigValidator.validate(config);
        AgentDefinitionConfig agentConfig = config.agent.resolve(null);
        ComponentInventory inventory = new ComponentInventory();

        inventory.register(ComponentInfo.active("config", "Configuration", "core", JamConfig.class.getSimpleName(),
                config, true, "application=" + config.application.name));

        EventBus eventBus = new DefaultEventBus();
        inventory.register(ComponentInfo.active("event-bus", "Event Bus", "core", EventBus.class.getSimpleName(),
                eventBus, true, "publish", "subscribe"));

        AuditSink configuredAudit = select(AuditSink.class, config.capability.audit.sink);
        RecordingAuditSink auditSink = new RecordingAuditSink(configuredAudit);
        inventory.register(ComponentInfo.active("audit", "Audit Sink", "core", AuditSink.class.getSimpleName(),
                configuredAudit, true, "decision-log", "recent-history"));

        MetricsCollector metrics = select(MetricsCollector.class, config.monitor.metrics);
        inventory.register(ComponentInfo.active("metrics", "Metrics Collector", "monitor",
                MetricsCollector.class.getSimpleName(), metrics, false, "counters", "timers"));
        Tracer tracer = select(Tracer.class, config.monitor.tracer);
        inventory.register(ComponentInfo.active("tracer", "Tracer", "monitor", Tracer.class.getSimpleName(),
                tracer, false, "spans"));
        LOG.info("Assembling Jam application '{}' (audit={}, metrics={}, tracer={})",
                config.application.name, config.capability.audit.sink, config.monitor.metrics,
                config.monitor.tracer);

        LifecycleManager lifecycle = new LifecycleManager();
        ClassLoader activeClassLoader = installPlugins(config.extension.dir, lifecycle, inventory);

        ModelBundle bundle = assembleModels(agentConfig, inventory);
        ModelOptions options = bundle.options();
        ChatModel chatModel = bundle.primary();

        MemoryStore memoryStore = select(MemoryStore.class,
                config.memory == null ? "in-memory" : config.memory.store);
        inventory.register(ComponentInfo.active("memory.store", "Memory Store", "memory",
                MemoryStore.class.getSimpleName(), memoryStore, true, "session", "facts", "episodes",
                "resident-block"));
        ContextAssembler contextAssembler = select(ContextAssembler.class, null);
        inventory.register(ComponentInfo.active("memory.context", "Context Assembler", "memory",
                ContextAssembler.class.getSimpleName(), contextAssembler, true, "system-prompt", "memory-window"));

        ToolRegistry toolRegistry = new ToolRegistry();
        toolRegistry.addProvider(new BuiltinToolProvider());
        toolRegistry.addProvider(new MemoryToolProvider(memoryStore));
        toolRegistry.addProvider(new SkillToolProvider());
        toolRegistry.addProvider(new McpToolProvider());
        inventory.register(ComponentInfo.active("tool.registry", "Tool Registry", "tool",
                ToolRegistry.class.getSimpleName(), toolRegistry, false, "builtin", "skill", "mcp"));

        DefaultToolInvoker toolInvoker = (DefaultToolInvoker)
                ExtensionLoader.getExtensionLoader(ToolInvoker.class).getExtension("default");
        toolInvoker.setToolProviders(List.of(toolRegistry));
        toolInvoker.setAllowedTools(agentConfig.tools);
        inventory.register(ComponentInfo.active("tool.invoker", "Tool Invoker", "tool",
                ToolInvoker.class.getSimpleName(), toolInvoker, true, "describe", "invoke"));

        Planner planner = select(Planner.class, null);
        inventory.register(ComponentInfo.active("orchestrator.planner", "Planner", "orchestrator",
                Planner.class.getSimpleName(), planner, true, "plan"));
        ActionExecutor actionExecutor = select(ActionExecutor.class, null);
        inventory.register(ComponentInfo.active("orchestrator.executor", "Action Executor", "orchestrator",
                ActionExecutor.class.getSimpleName(), actionExecutor, true, "execute"));
        Reflector reflector = select(Reflector.class, null);
        inventory.register(ComponentInfo.active("orchestrator.reflector", "Reflector", "orchestrator",
                Reflector.class.getSimpleName(), reflector, true, "reflect"));
        Verifier verifier = select(Verifier.class, null);
        inventory.register(ComponentInfo.active("logic.verifier", "Answer Verifier", "logic",
                Verifier.class.getSimpleName(), verifier, true, "verify", "evidence"));
        boolean autoRouting = agentConfig.routing != null
                && "auto".equalsIgnoreCase(agentConfig.routing.mode);
        AgentRouter router = select(AgentRouter.class, autoRouting ? "auto" : null);
        inventory.register(ComponentInfo.active("orchestrator.router", "Agent Router", "orchestrator",
                AgentRouter.class.getSimpleName(), router, true, "route",
                "mode=" + (autoRouting ? "auto" : "fixed")));

        AgentDefinition definition = toDefinition(agentConfig, options);
        DefaultAgentRuntime runtime = (DefaultAgentRuntime)
                ExtensionLoader.getExtensionLoader(AgentRuntime.class).getExtension("default");
        runtime.setDefinition(definition);
        runtime.setEventBus(eventBus);
        runtime.setMemoryStore(memoryStore);
        runtime.setContextAssembler(contextAssembler);
        runtime.setToolInvoker(toolInvoker);
        runtime.setPlanner(planner);
        runtime.setActionExecutor(actionExecutor);
        runtime.setReflector(reflector);
        runtime.setRouter(router);
        runtime.setModels(bundle.models());
        runtime.setModelProfiles(bundle.profiles());
        runtime.setLongContextThreshold(agentConfig.routing == null
                ? 4000 : agentConfig.routing.longContextThreshold);
        runtime.setFallbackModel(agentConfig.routing == null ? "" : agentConfig.routing.fallback);
        runtime.setVerifier(verifier);
        runtime.setAnswerSelector(new VoteAnswerSelector());
        ExecutionConfig execution = config.logic.execution == null
                ? new ExecutionConfig() : config.logic.execution;
        runtime.setExecutionPolicy(new DefaultExecutionPolicy(execution.mode, execution.maxActions,
                execution.maxRevisions, execution.candidatesEasy, execution.candidatesMedium,
                execution.candidatesHard, execution.maxCandidates));
        MemoryConfig memory = config.memory == null ? new MemoryConfig() : config.memory;
        runtime.setMemoryScope(memory.scope);
        runtime.setResidentBudget(memory.residentBudget);
        inventory.register(ComponentInfo.active("agent.runtime", "Agent Runtime", "agent",
                AgentRuntime.class.getSimpleName(), runtime, true, "chat", "tools", "sessions"));

        Map<String, AgentSession> sessions = new ConcurrentHashMap<>();
        DefaultAgentControl control = new DefaultAgentControl(runtime, memoryStore, toolInvoker,
                chatModel, eventBus, sessions);
        inventory.register(ComponentInfo.active("agent.control", "Agent Control", "agent",
                DefaultAgentControl.class.getSimpleName(), control, true, "sub-agent", "memory",
                "tools", "events"));

        LogicEngine logicEngine = assembleLogic(config, runtime, inventory);

        WhitelistPolicy policy = new WhitelistPolicy(config.capability.mode, config.capability.whitelist);
        CapabilityLoader capabilityLoader = new CapabilityLoader(policy, auditSink, eventBus, control,
                activeClassLoader);
        inventory.register(ComponentInfo.active("capability.loader", "Capability Loader", "capability",
                CapabilityLoader.class.getSimpleName(), capabilityLoader, false, "manifest", "whitelist",
                "hooks"));
        capabilityLoader.loadAll();

        CapabilityHost capabilityHost = new CapabilityHost(capabilityLoader.getRegistry());
        capabilityHost.refresh();
        toolRegistry.addProvider(capabilityHost);
        // Rebuild the invoker index so capability actions become visible.
        toolInvoker.setToolProviders(List.of(toolRegistry));
        inventory.register(ComponentInfo.active("capability.host", "Capability Host", "capability",
                CapabilityHost.class.getSimpleName(), capabilityHost, false, "private-actions",
                "permission-guard"));

        inventory.verifyRequired();
        LOG.info("Core components verified: {}", inventory.components().size());

        // Features come from the tools themselves; jam.ui.features only overrides presentation.
        UiFeatureCatalog featureCatalog = UiFeatureCatalog.fromTools(
                toolInvoker.tools(), config.ui.features);
        List<String> knownTools = toolInvoker.describe().stream().map(ToolDescriptor::name).toList();
        for (UiFeature feature : featureCatalog.features()) {
            for (String tool : feature.tools()) {
                if (!knownTools.contains(tool)) {
                    LOG.warn("UI feature '{}' references tool '{}' which is not registered",
                            feature.id(), tool);
                }
            }
        }
        if (!featureCatalog.features().isEmpty()) {
            LOG.info("UI features: {}", featureCatalog.features().stream().map(UiFeature::id).toList());
        }

        JamApplication application = new JamApplication(config, runtime, chatModel, memoryStore,
                toolInvoker, toolRegistry, eventBus, capabilityLoader, capabilityHost, control,
                lifecycle, sessions, inventory, auditSink, featureCatalog);
        if (logicEngine != null) {
            LOG.info("Logic engine '{}' enabled with threshold {}", logicEngine.name(), logicEngine.threshold());
        }
        startUi(config, application, inventory, lifecycle);
        return application;
    }

    private LogicEngine assembleLogic(JamConfig config, DefaultAgentRuntime runtime,
                                      ComponentInventory inventory) {
        if (!config.logic.enabled) {
            inventory.register(new ComponentInfo("logic.engine", "Logic Engine", "logic",
                    LogicEngine.class.getSimpleName(), "", false, "disabled",
                    List.of("intent", "rules", "context", "loop", "score")));
            return null;
        }
        LogicEngine engine = ExtensionLoader.getExtensionLoader(LogicEngine.class)
                .getExtension(config.logic.engine == null || config.logic.engine.isBlank()
                        ? "default" : config.logic.engine);
        if (engine == null) {
            throw new IllegalStateException("Logic engine '" + config.logic.engine + "' is not available");
        }

        IntentClassifier intentClassifier = select(IntentClassifier.class, config.logic.intent);
        TaskRuleEngine ruleEngine = select(TaskRuleEngine.class, config.logic.rules);
        ContextManager contextManager = select(ContextManager.class, config.logic.context);
        LoopController loopController = select(LoopController.class, config.logic.loop);
        AnswerScorer answerScorer = select(AnswerScorer.class, config.logic.scorer);

        if (engine instanceof io.jam.logic.DefaultLogicEngine defaultEngine) {
            defaultEngine.setThreshold(config.logic.answerThreshold);
            defaultEngine.setMaxContextMessages(config.logic.maxContextMessages);
            defaultEngine.setIntentClassifier(intentClassifier);
            defaultEngine.setRuleEngine(ruleEngine);
            defaultEngine.setContextManager(contextManager);
            defaultEngine.setLoopController(loopController);
            defaultEngine.setAnswerScorer(answerScorer);
        }
        runtime.setLogicEngine(engine);

        inventory.register(ComponentInfo.active("logic.engine", "Logic Engine", "logic",
                LogicEngine.class.getSimpleName(), engine, true, "classify", "rules", "context",
                "loop", "score"));
        inventory.register(ComponentInfo.active("logic.intent", "Intent Classifier", "logic",
                IntentClassifier.class.getSimpleName(), intentClassifier, false, "greeting", "question",
                "tool-task", "memory"));
        inventory.register(ComponentInfo.active("logic.rules", "Task Rule Engine", "logic",
                TaskRuleEngine.class.getSimpleName(), ruleEngine, false, "input", "tool-availability",
                "step-budget"));
        inventory.register(ComponentInfo.active("logic.context", "Context Manager", "logic",
                ContextManager.class.getSimpleName(), contextManager, false, "memory-window", "trimming"));
        inventory.register(ComponentInfo.active("logic.loop", "Loop Controller", "logic",
                LoopController.class.getSimpleName(), loopController, false, "score-threshold",
                "step-budget"));
        inventory.register(ComponentInfo.active("logic.scorer", "Answer Scorer", "logic",
                AnswerScorer.class.getSimpleName(), answerScorer, false, "overlap", "tool-evidence"));
        return engine;
    }

    private void startUi(JamConfig config, JamApplication application, ComponentInventory inventory,
                         LifecycleManager lifecycle) {
        String type = config.ui.type == null ? "none" : config.ui.type.trim().toLowerCase();
        if (type.isEmpty() || "none".equals(type)) {
            LOG.info("UI disabled (jam.ui.type=none)");
            return;
        }
        UiProvider provider = ExtensionLoader.getExtensionLoader(UiProvider.class).getExtension(type);
        if (provider == null) {
            throw new IllegalStateException("UI type '" + type + "' is not available on the classpath; "
                    + "add the jam-ui-" + type + " module");
        }
        provider.start(new JamUiContext(application), new UiOptions(config.ui.host, config.ui.port));
        application.attachUi(provider);
        lifecycle.register(provider::stop);
        inventory.register(ComponentInfo.active("ui." + type, "UI (" + type + ")", "ui",
                UiProvider.class.getSimpleName(), provider, false, "components", "chat", "capabilities",
                "audit"));
        LOG.info("UI '{}' started", type);
    }

    private ClassLoader installPlugins(String directory, LifecycleManager lifecycle,
                                       ComponentInventory inventory) {
        ClassLoader base = Thread.currentThread().getContextClassLoader();
        URL[] urls = PluginScanner.scan(directory);
        if (urls.length == 0) {
            inventory.register(new ComponentInfo("plugin-loader", "Plugin Loader", "extension",
                    PluginClassLoader.class.getSimpleName(), "", false, "skipped",
                    List.of("dir=" + directory)));
            return base;
        }
        PluginClassLoader pluginClassLoader = new PluginClassLoader(urls, base);
        Thread.currentThread().setContextClassLoader(pluginClassLoader);
        lifecycle.register(pluginClassLoader);
        lifecycle.register(() -> Thread.currentThread().setContextClassLoader(base));
        inventory.register(ComponentInfo.active("plugin-loader", "Plugin Loader", "extension",
                PluginClassLoader.class.getSimpleName(), pluginClassLoader, false,
                "jars=" + urls.length));
        LOG.info("Installed {} plugin jar(s) from {}", urls.length, directory);
        return pluginClassLoader;
    }

    private ModelBundle assembleModels(AgentDefinitionConfig agentConfig, ComponentInventory inventory) {
        List<ModelConfig> configs = new ArrayList<>();
        configs.add(agentConfig.model);
        if (agentConfig.models != null) {
            configs.addAll(agentConfig.models);
        }
        Map<String, ChatModel> models = new LinkedHashMap<>();
        Map<String, ModelProfile> profiles = new LinkedHashMap<>();
        Map<String, LlmProvider> providers = new LinkedHashMap<>();
        ChatModel primary = null;
        ModelOptions primaryOptions = null;
        for (int index = 0; index < configs.size(); index++) {
            ModelConfig config = configs.get(index);
            LlmProvider provider = providers.get(config.provider);
            if (provider == null) {
                provider = select(LlmProvider.class, config.provider);
                providers.put(config.provider, provider);
                String componentId = providers.size() == 1
                        ? "llm.provider" : "llm.provider." + config.provider;
                inventory.register(ComponentInfo.active(componentId,
                        "LLM Provider: " + config.provider, "llm",
                        LlmProvider.class.getSimpleName(), provider, true, config.provider));
            }
            ModelOptions options = new ModelOptions(config.provider, config.name, config.temperature,
                    config.maxTokens, config.baseUrl, config.apiKey);
            ChatModel chatModel = provider.create(options);
            String id = profileId(config, index);
            models.put(id, chatModel);
            models.putIfAbsent(options.provider(), chatModel);
            models.putIfAbsent(options.model(), chatModel);
            profiles.put(id, new ModelProfile(id, options,
                    config.tags == null ? Set.of() : new LinkedHashSet<>(config.tags),
                    config.contextWindow, config.priority));
            if (index == 0) {
                primary = chatModel;
                primaryOptions = options;
            }
        }
        inventory.register(ComponentInfo.active("llm.chat-model", "Chat Model", "llm",
                ChatModel.class.getSimpleName(), primary, true, "chat", "tool-calls",
                "profiles=" + String.join(",", profiles.keySet())));
        LOG.info("Assembled {} model profile(s): {}", profiles.size(), profiles.keySet());
        return new ModelBundle(primary, primaryOptions, models, profiles);
    }

    private String profileId(ModelConfig config, int index) {
        if (config.id != null && !config.id.isBlank()) {
            return config.id.trim();
        }
        if (index == 0) {
            return config.provider;
        }
        String name = config.name == null || config.name.isBlank()
                ? String.valueOf(index) : config.name;
        return config.provider + ":" + name;
    }

    private record ModelBundle(ChatModel primary, ModelOptions options,
            Map<String, ChatModel> models, Map<String, ModelProfile> profiles) {
    }

    private AgentDefinition toDefinition(AgentDefinitionConfig source, ModelOptions options) {
        AgentDefinition def = new AgentDefinition()
                .setName(source.name)
                .setSystemPrompt(source.systemPrompt)
                .setModel(options)
                .setTools(source.tools)
                .setCapabilities(source.capabilities)
                .setMaxSteps(source.maxSteps)
                .setHeadlessApprovalPolicy(source.headlessApprovalPolicy)
                .setSandboxLevel(SandboxLevel.parse(source.sandboxLevel));
        if (source.workspaceDir != null && !source.workspaceDir.isBlank()) {
            def.setWorkspaceDir(source.workspaceDir);
        }
        return def;
    }

    private <T> T select(Class<T> type, String name) {
        ExtensionLoader<T> loader = ExtensionLoader.getExtensionLoader(type);
        if (name == null || name.isBlank()) {
            return loader.getDefaultExtension();
        }
        return loader.getExtension(name);
    }
}
