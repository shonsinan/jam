package io.jam.agent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.common.event.AgentEvent;
import io.jam.common.event.EventBus;
import io.jam.common.exception.JamException;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import io.jam.llm.ModelProfile;
import io.jam.llm.Role;
import io.jam.llm.ToolCall;
import io.jam.llm.ToolSpec;
import io.jam.logic.LogicEngine;
import io.jam.logic.execution.AnswerSelector;
import io.jam.logic.execution.ExecutionBudget;
import io.jam.logic.execution.ExecutionPolicy;
import io.jam.logic.memory.FactExtractor;
import io.jam.logic.verify.VerificationReport;
import io.jam.logic.verify.VerificationRequest;
import io.jam.logic.verify.Verifier;
import io.jam.logic.context.ContextRequest;
import io.jam.logic.context.ManagedContext;
import io.jam.logic.intent.Intent;
import io.jam.logic.intent.IntentResult;
import io.jam.logic.loop.LoopDecision;
import io.jam.logic.loop.LoopState;
import io.jam.logic.rule.TaskContext;
import io.jam.logic.rule.TaskDecision;
import io.jam.logic.score.ScoreRequest;
import io.jam.logic.score.ScoreResult;
import io.jam.memory.BuildContext;
import io.jam.memory.ContextAssembler;
import io.jam.memory.FactKind;
import io.jam.memory.MemoryRecord;
import io.jam.memory.MemoryStore;
import io.jam.memory.SemanticFact;
import io.jam.orchestrator.execute.ActionExecutor;
import io.jam.orchestrator.execute.ActionResult;
import io.jam.orchestrator.execute.ExecutionContext;
import io.jam.orchestrator.plan.Plan;
import io.jam.orchestrator.plan.PlanStep;
import io.jam.orchestrator.plan.PlanValidation;
import io.jam.orchestrator.plan.PlanValidator;
import io.jam.orchestrator.plan.Planner;
import io.jam.orchestrator.plan.PlanningContext;
import io.jam.orchestrator.reflect.Reflection;
import io.jam.orchestrator.reflect.ReflectionContext;
import io.jam.orchestrator.reflect.Reflector;
import io.jam.orchestrator.route.AgentRouter;
import io.jam.orchestrator.route.RoutedModel;
import io.jam.orchestrator.route.RoutingContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolInvoker;
import io.jam.tool.ToolPermission;
import io.jam.tool.Tool;
import io.jam.ui.InteractionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Default agent loop: assemble context, plan, call the model, execute tool steps, reflect and
 * persist memory.
 */
public class DefaultAgentRuntime implements AgentRuntime {

    public static final String TOPIC_SESSION_START = "session.start";
    public static final String TOPIC_SESSION_END = "session.end";
    public static final String TOPIC_BEFORE_MODEL_CALL = "before.model.call";
    public static final String TOPIC_AFTER_MODEL_CALL = "after.model.call";
    public static final String TOPIC_TOOL_AFTER = "tool.after";
    public static final String TOPIC_LOGIC_DECISION = "logic.decision";
    public static final String TOPIC_INTERACTION = "interaction";

    private static final Logger LOG = LoggerFactory.getLogger(DefaultAgentRuntime.class);

    private final ObjectMapper mapper = new ObjectMapper();

    private AgentDefinition definition = new AgentDefinition();
    private EventBus eventBus;
    private MemoryStore memoryStore;
    private ContextAssembler contextAssembler;
    private ToolInvoker toolInvoker;
    private Planner planner;
    private ActionExecutor actionExecutor;
    private Reflector reflector;
    private AgentRouter router;
    private LogicEngine logicEngine;
    private Map<String, ChatModel> models = Map.of();
    private Map<String, ModelProfile> modelProfiles = Map.of();
    private int longContextThreshold = 4000;
    private String fallbackModel = "";
    private ExecutionPolicy executionPolicy;
    private AnswerSelector answerSelector;
    private Verifier verifier;
    private FactExtractor factExtractor;
    private String memoryScope = "default";
    private int residentBudget = 600;
    private final ExecutorService toolExecutor = Executors.newCachedThreadPool();

    public AgentDefinition getDefinition() {
        return definition;
    }

    public void setDefinition(AgentDefinition definition) {
        this.definition = definition;
    }

    public void setEventBus(EventBus eventBus) {
        this.eventBus = eventBus;
    }

    public void setMemoryStore(MemoryStore memoryStore) {
        this.memoryStore = memoryStore;
    }

    public void setContextAssembler(ContextAssembler contextAssembler) {
        this.contextAssembler = contextAssembler;
    }

    public void setToolInvoker(ToolInvoker toolInvoker) {
        this.toolInvoker = toolInvoker;
    }

    public void setPlanner(Planner planner) {
        this.planner = planner;
    }

    public void setActionExecutor(ActionExecutor actionExecutor) {
        this.actionExecutor = actionExecutor;
    }

    public void setReflector(Reflector reflector) {
        this.reflector = reflector;
    }

    public void setRouter(AgentRouter router) {
        this.router = router;
    }

    public void setLogicEngine(LogicEngine logicEngine) {
        this.logicEngine = logicEngine;
    }

    public void setModels(Map<String, ChatModel> models) {
        // Preserve insertion order: the router's last-resort "first entry" must be deterministic
        this.models = models == null ? Map.of() : new LinkedHashMap<>(models);
    }

    public void setModelProfiles(Map<String, ModelProfile> modelProfiles) {
        this.modelProfiles = modelProfiles == null ? Map.of() : Map.copyOf(modelProfiles);
    }

    public void setLongContextThreshold(int longContextThreshold) {
        this.longContextThreshold = longContextThreshold <= 0 ? 4000 : longContextThreshold;
    }

    public void setFallbackModel(String fallbackModel) {
        this.fallbackModel = fallbackModel == null ? "" : fallbackModel;
    }

    public void setExecutionPolicy(ExecutionPolicy executionPolicy) {
        this.executionPolicy = executionPolicy;
    }

    public void setAnswerSelector(AnswerSelector answerSelector) {
        this.answerSelector = answerSelector;
    }

    public void setVerifier(Verifier verifier) {
        this.verifier = verifier;
    }

    public void setFactExtractor(FactExtractor factExtractor) {
        this.factExtractor = factExtractor;
    }

    public void setMemoryScope(String memoryScope) {
        this.memoryScope = memoryScope == null || memoryScope.isBlank() ? "default" : memoryScope;
    }

    public void setResidentBudget(int residentBudget) {
        this.residentBudget = residentBudget <= 0 ? 600 : residentBudget;
    }

    /**
     * Bulk dependency injection called by the assembler through the {@link AgentRuntime}
     * interface, so no cast to this concrete class is needed. Each key is a component role
     * name; missing keys are silently skipped, keeping the runtime usable in minimal setups.
     */
    @Override
    @SuppressWarnings("unchecked")
    public void configure(Map<String, Object> components) {
        setDefinition(getOr(components, "definition", AgentDefinition.class, this.definition));
        setEventBus(getOr(components, "eventBus", EventBus.class, null));
        setMemoryStore(getOr(components, "memoryStore", MemoryStore.class, null));
        setContextAssembler(getOr(components, "contextAssembler", ContextAssembler.class, null));
        setToolInvoker(getOr(components, "toolInvoker", ToolInvoker.class, null));
        setPlanner(getOr(components, "planner", Planner.class, null));
        setActionExecutor(getOr(components, "actionExecutor", ActionExecutor.class, null));
        setReflector(getOr(components, "reflector", Reflector.class, null));
        setRouter(getOr(components, "router", AgentRouter.class, null));
        Object modelsObj = components.get("models");
        if (modelsObj instanceof Map<?, ?> models) {
            setModels((Map<String, ChatModel>) models);
        }
        Object profilesObj = components.get("modelProfiles");
        if (profilesObj instanceof Map<?, ?> profiles) {
            setModelProfiles((Map<String, ModelProfile>) profiles);
        }
        setLogicEngine(getOr(components, "logicEngine", LogicEngine.class, null));
        setVerifier(getOr(components, "verifier", Verifier.class, null));
        setFactExtractor(getOr(components, "factExtractor", FactExtractor.class, null));
        Object selector = components.get("answerSelector");
        if (selector instanceof AnswerSelector as) {
            setAnswerSelector(as);
        }
        Object policy = components.get("executionPolicy");
        if (policy instanceof ExecutionPolicy ep) {
            setExecutionPolicy(ep);
        }
        // Config scalars: pulled from the component map when present, keeping the assembler
        // free of casts to the concrete runtime class.
        Object threshold = components.get("longContextThreshold");
        if (threshold instanceof Number n) {
            setLongContextThreshold(n.intValue());
        }
        Object fallback = components.get("fallbackModel");
        if (fallback instanceof String s) {
            setFallbackModel(s);
        }
        Object scope = components.get("memoryScope");
        if (scope instanceof String s) {
            setMemoryScope(s);
        }
        Object budget = components.get("residentBudget");
        if (budget instanceof Number n) {
            setResidentBudget(n.intValue());
        }
    }

    private static <T> T getOr(Map<String, Object> map, String key, Class<T> type, T fallback) {
        Object value = map.get(key);
        return type.isInstance(value) ? type.cast(value) : fallback;
    }

    /**
     * Derives the memory scope for this request. When a userId is present it is combined with the
     * configured scope as {@code "user-<userId>"} so that semantic facts and episodes are isolated
     * per user. A blank userId falls back to the configured scope (shared memory).
     */
    private String effectiveScope(String userId) {
        if (userId == null || userId.isBlank()) {
            return memoryScope;
        }
        return "user-" + userId;
    }

    @Override
    public AgentResponse chat(AgentSession session, AgentRequest request) {
        if (session == null) {
            throw new IllegalArgumentException("AgentSession must not be null");
        }
        if (request == null || request.input() == null) {
            throw new IllegalArgumentException("AgentRequest.input must not be null");
        }
        if (contextAssembler == null || toolInvoker == null || planner == null
                || actionExecutor == null || reflector == null || router == null) {
            throw new JamException("Agent runtime is not fully assembled");
        }

        boolean freshSession = session.getHistory().isEmpty();
        if (request.toolPermission() != null) {
            session.setToolPermission(request.toolPermission());
        } else if (freshSession) {
            session.setToolPermission(definition.getToolPermission());
        }
        ToolPermission toolPermission = session.getToolPermission();
        if (freshSession) {
            publish(TOPIC_SESSION_START, session.getId(), request.input());
        }

        List<ToolDescriptor> registered = toolInvoker.describe();
        Set<String> allowedTools = request.allowedTools();
        List<ToolDescriptor> descriptors = allowedTools == null
                ? registered
                : registered.stream().filter(descriptor -> allowedTools.contains(descriptor.name())).toList();

        // Apply sandbox-level tool filtering
        SandboxLevel sandbox = definition.getSandboxLevel();
        Set<String> blockedBySandbox = sandbox.blockedTools();
        LOG.info("sandbox level={}, workspaceDir={}, blockedTools={}",
                sandbox, definition.getWorkspaceDir(), blockedBySandbox);
        if (!blockedBySandbox.isEmpty()) {
            int before = descriptors.size();
            List<String> beforeNames = descriptors.stream().map(ToolDescriptor::name).toList();
            descriptors = descriptors.stream()
                    .filter(descriptor -> !blockedBySandbox.contains(descriptor.name()))
                    .toList();
            List<String> afterNames = descriptors.stream().map(ToolDescriptor::name).toList();
            LOG.info("sandbox filtering: before={} after={} removed={} beforeTools={} afterTools={}",
                    before, descriptors.size(), before - descriptors.size(), beforeNames, afterNames);
        }
        // Build sandbox attributes for ToolContext
        Map<String, Object> sandboxAttrs = new LinkedHashMap<>();
        sandboxAttrs.put("sandbox.level", sandbox.name().toLowerCase());
        if (definition.getWorkspaceDir() != null && !definition.getWorkspaceDir().isBlank()) {
            sandboxAttrs.put("sandbox.workspaceDir", definition.getWorkspaceDir());
        }

        Intent intent = Intent.UNKNOWN;
        int maxSteps = definition.getMaxSteps();
        if (logicEngine != null) {
            IntentResult intentResult = logicEngine.classify(request.input());
            intent = intentResult.intent();
            publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                    "stage", "intent",
                    "intent", intentResult.intent().name(),
                    "confidence", intentResult.confidence(),
                    "reason", intentResult.reason(),
                    "entities", intentResult.entities()));
            TaskDecision decision = logicEngine.applyRules(new TaskContext(
                    intent, request.input(), maxSteps, toolNames(descriptors), 0));
            if (!decision.allowed()) {
                String answer = "请求被任务规则拒绝：" + decision.reason();
                persist(session, request.input(), answer);
                publish(TOPIC_SESSION_END, session.getId(), answer);
                return new AgentResponse(session.getId(), answer, List.of(), 0, "denied");
            }
            maxSteps = Math.max(1, decision.maxSteps());
            publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                    "stage", "rules",
                    "allowed", true,
                    "maxSteps", maxSteps,
                    "signals", decision.signals()));
        }

        ExecutionBudget budget = null;
        if (executionPolicy != null) {
            budget = executionPolicy.resolve(intent, request.input(), maxSteps);
            maxSteps = Math.min(maxSteps, budget.maxActions());
            publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                    "stage", "budget",
                    "tier", budget.tier().name(),
                    "candidates", budget.candidates(),
                    "maxActions", budget.maxActions(),
                    "maxRevisions", budget.maxRevisions()));
        }

        List<MemoryRecord> memories = memoryStore == null ? List.of() : memoryStore.load(session.getId(), 20);
        String effectiveScope = effectiveScope(request.userId());
        LOG.debug("chat sessionId={} userId={} configuredScope={} effectiveScope={}",
                session.getId(), request.userId(), memoryScope, effectiveScope);
        String residentBlock = memoryStore == null
                ? "" : memoryStore.renderResident(effectiveScope, residentBudget);
        List<Message> messages;
        if (logicEngine != null) {
            ManagedContext managed = logicEngine.manageContext(new ContextRequest(
                    intent, definition.getSystemPrompt(), memories, request.input(), 0, residentBlock));
            messages = new ArrayList<>(managed.messages());
        } else {
            messages = new ArrayList<>(contextAssembler.assemble(new BuildContext(session.getId(),
                    definition.getSystemPrompt(), request.input(), memories, residentBlock)));
        }

        Plan plan = planner.plan(new PlanningContext(session.getId(), request.input(), messages, descriptors));
        PlanValidation planValidation = PlanValidator.validate(plan, toolNames(descriptors));
        LOG.debug("plan generated sessionId={} steps={} valid={} errors={} objective='{}'",
                session.getId(), plan.steps().size(), planValidation.valid(),
                planValidation.errors(), plan.objective());
        for (PlanStep ps : plan.steps()) {
            LOG.debug("plan step [{}] type={} desc='{}'", ps.index(), ps.type(), ps.description());
        }
        publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                "stage", "plan",
                "valid", planValidation.valid(),
                "errors", planValidation.errors()));
        if (!planValidation.valid()) {
            LOG.warn("plan validation failed, falling back to single respond step. errors={}",
                    planValidation.errors());
            plan = new Plan(request.input(),
                    List.of(new PlanStep(0, "respond", request.input(), Map.of())));
        }

        // --- Plan-driven execution mode ---
        // When enabled, iterate over Plan steps sequentially: "think" steps call the model
        // for intermediate reasoning, "tool" steps call the model with tool specs and execute
        // any returned tool calls, "respond" steps produce the final answer.
        // When disabled (default), the plan is appended to the system prompt as a roadmap
        // and the model loop drives execution via function calling.
        // (The call is deferred to after routing and specs setup below.)

        appendPlan(messages, plan);

        int estimatedTokens = estimateTokens(messages);
        RoutedModel routed = router.route(new RoutingContext(session.getId(), definition.getModel(),
                models, modelProfiles, request.input(), intent.name(), estimatedTokens,
                longContextThreshold, fallbackModel));
        if (routed == null || routed.model() == null) {
            throw new JamException("No chat model available for provider '"
                    + definition.getModel().provider() + "'");
        }
        ChatModel model = routed.model();
        ModelOptions modelOptions = routed.options() == null ? definition.getModel() : routed.options();
        LOG.debug("Routed model '{}' (provider={}) for intent {} with ~{} tokens",
                routed.id(), modelOptions.provider(), intent, estimatedTokens);
        Map<String, Object> routing = new LinkedHashMap<>();
        routing.put("stage", "model");
        routing.put("model", routed.id() == null ? modelOptions.model() : routed.id());
        routing.put("provider", modelOptions.provider());
        routing.put("intent", intent.name());
        routing.put("estimatedTokens", estimatedTokens);
        publish(TOPIC_LOGIC_DECISION, session.getId(), routing);

        // Tool stub lazy-loading (ch05): beyond the threshold, advertise stubs to keep the
        // static prefix small; full schemas are injected into the history tail on first call
        Set<String> stubbedTools = new HashSet<>();
        List<ToolSpec> specs = buildSpecs(descriptors, definition.getToolStubThreshold(), stubbedTools);
        if (!stubbedTools.isEmpty()) {
            LOG.info("tool stub lazy-loading: {} tools stubbed beyond threshold {}. stubs={} sessionId={}",
                    stubbedTools.size(), definition.getToolStubThreshold(), stubbedTools, session.getId());
        }
        Set<String> loadedStubTools = new HashSet<>();

        int steps = 0;
        int revisions = 0;
        String answer = null;
        String finishReason = "stop";
        boolean toolUsed = false;
        boolean hadError = false;
        boolean verificationFailed = false;
        // Stall detection: signatures of recent per-step tool results (name + output)
        int stallLimit = definition.getStallLimit();
        Deque<String> recentToolSignatures = new ArrayDeque<>();
        // Global time budget: 0 means no limit (checked with monotonic clock)
        long totalTimeoutSeconds = definition.getTotalTimeoutSeconds();
        long runStartNanos = System.nanoTime();
        // Per-session usage ledger: cache hit rate and weighted cost are accountable (ch05)
        SessionUsageLedger usageLedger = new SessionUsageLedger();

        // Plan-driven execution: when enabled, skip the model loop and execute Plan steps directly
        if (definition.isPlanDriven()) {
            return executePlanDriven(session, request, plan, messages, descriptors, specs, model,
                    modelOptions, intent, effectiveScope, sandboxAttrs, toolPermission,
                    usageLedger, runStartNanos, totalTimeoutSeconds);
        }

        while (steps < maxSteps) {
            if (totalTimeoutSeconds > 0
                    && (System.nanoTime() - runStartNanos) / 1_000_000_000L >= totalTimeoutSeconds) {
                LOG.warn("global time budget exhausted ({}s), exit loop. sessionId={} steps={}",
                        totalTimeoutSeconds, session.getId(), steps);
                if (answer == null) {
                    answer = "已达到全局时间预算（" + totalTimeoutSeconds + "s），未得到最终回复";
                }
                finishReason = "timeout_budget";
                break;
            }
            steps++;

            // Context refresh: every N steps, rebuild context with updated memory so the model
            // sees fresh information discovered during the loop (e.g., tool results externalized
            // to memory, facts written by memory_write). 0 disables.
            int refreshInterval = definition.getContextRefreshInterval();
            if (refreshInterval > 0 && steps > 1 && steps % refreshInterval == 0
                    && logicEngine != null && memoryStore != null) {
                LOG.info("context refresh at step {} (interval={}). sessionId={}",
                        steps, refreshInterval, session.getId());
                List<MemoryRecord> refreshedMemories = memoryStore.load(session.getId(), 20);
                String refreshedResident = memoryStore.renderResident(effectiveScope, residentBudget);
                ManagedContext refreshed = logicEngine.manageContext(new ContextRequest(
                        intent, definition.getSystemPrompt(), refreshedMemories,
                        request.input(), 0, refreshedResident));
                // Preserve tool results from the current loop by appending them after the refreshed base.
                List<Message> refreshedMessages = new ArrayList<>(refreshed.messages());
                // Keep recent tool interaction messages that were added during the loop
                int currentSize = messages.size();
                // Find the boundary: after the initial user input in the refreshed context
                int baseSize = refreshedMessages.size();
                // Append any messages beyond what the refreshed context already covers
                if (currentSize > baseSize) {
                    // The refreshed context already has system+memory+user; append loop messages
                    // (assistant+tool pairs) from the original that came after the initial setup
                    int startIdx = Math.max(0, findLastUserIndex(messages) + 1);
                    for (int mi = startIdx; mi < currentSize; mi++) {
                        refreshedMessages.add(messages.get(mi));
                    }
                }
                messages = refreshedMessages;
                publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                        "stage", "context_refresh", "step", steps));
            }

            publish(TOPIC_BEFORE_MODEL_CALL, session.getId(), Map.of("step", steps));
            ChatResponse response = callModelWithRetry(model, ChatRequest.builder()
                    .messages(messages)
                    .tools(specs)
                    .model(modelOptions.model())
                    .temperature(modelOptions.temperature())
                    .maxTokens(modelOptions.maxTokens())
                    .build(), session.getId(), steps);
            if (response == null) {
                // Retries exhausted on the routed model — degrade to the fallback tier when one
                // is configured, differs from the current model, and time budget remains.
                ChatModel fallback = resolveFallbackModel(model);
                if (fallback != null && timeBudgetRemains(runStartNanos, totalTimeoutSeconds)) {
                    LOG.warn("degrading to fallback model '{}' after retries exhausted. sessionId={} step={}",
                            fallbackModel, session.getId(), steps);
                    publish("model_fallback", session.getId(), Map.of(
                            "step", steps, "to", fallbackModel));
                    model = fallback;
                    response = callModelWithRetry(model, ChatRequest.builder()
                            .messages(messages)
                            .tools(specs)
                            .model(modelOptions.model())
                            .temperature(modelOptions.temperature())
                            .maxTokens(modelOptions.maxTokens())
                            .build(), session.getId(), steps);
                }
                if (response == null) {
                    // Controlled exit instead of crashing the loop and losing the trajectory.
                    answer = "模型调用失败（已按策略重试），本次运行结束";
                    finishReason = "model_error";
                    LOG.error("model call failed after retries, exit loop. sessionId={} steps={}",
                            session.getId(), steps);
                    break;
                }
            }
            publish(TOPIC_AFTER_MODEL_CALL, session.getId(), response);
            usageLedger.record(response.usage());
            publish("cache.usage", session.getId(), usageLedger.snapshot());

            if (response.hasToolCalls()) {
                messages.add(Message.assistant(response.content(), response.toolCalls()));
                List<String> stepResults = new ArrayList<>();

                // --- Phase 1: preprocess all tool calls (parse, validate, approve, stub) ---
                // Tools that pass all checks are collected for parallel execution.
                // Tools that fail are handled inline (error messages added to messages).
                record ReadyCall(ToolCall call, Map<String, Object> arguments, Map<String, Object> params) {}
                List<ReadyCall> readyCalls = new ArrayList<>();

                for (ToolCall call : response.toolCalls()) {
                    ParsedArguments parsed = parseArguments(call.arguments());
                    if (parsed.error() != null) {
                        String content = "ERROR: 工具参数不是合法 JSON: " + parsed.error();
                        LOG.warn("malformed tool arguments, feeding back to model. tool={} sessionId={} error={}",
                                call.name(), session.getId(), parsed.error());
                        toolUsed = true;
                        hadError = true;
                        stepResults.add(call.name() + "\n" + content);
                        messages.add(Message.tool(call.id(), call.name(), content));
                        publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                        answer = content;
                        continue;
                    }
                    Map<String, Object> arguments = parsed.arguments();
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("tool", call.name());
                    params.put("arguments", arguments);
                    boolean permitted = descriptors.stream()
                            .anyMatch(descriptor -> descriptor.name().equals(call.name()));
                    if (!permitted) {
                        ActionResult denied = ActionResult.error("Tool '" + call.name()
                                + "' is not enabled for this turn; ask the user to activate it");
                        String content = "ERROR: " + denied.output();
                        toolUsed = true;
                        hadError = true;
                        stepResults.add(call.name() + "\n" + content);
                        messages.add(Message.tool(call.id(), call.name(), content));
                        publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                        answer = content;
                        continue;
                    }

                    if (stubbedTools.contains(call.name()) && loadedStubTools.add(call.name())) {
                        String schema = descriptors.stream()
                                .filter(d -> d.name().equals(call.name()))
                                .findFirst()
                                .map(ToolDescriptor::parametersJson)
                                .orElse("{}");
                        String content = "工具 '" + call.name() + "' 为延迟加载工具，完整参数定义已注入："
                                + schema + "。请参照定义重新发起调用。";
                        LOG.info("lazy-loading stub tool, full schema injected. tool={} sessionId={}",
                                call.name(), session.getId());
                        messages.add(Message.system(content));
                        stepResults.add(call.name() + "\n" + content);
                        messages.add(Message.tool(call.id(), call.name(),
                                "完整定义已加载，请重新调用 " + call.name()));
                        publish(TOPIC_TOOL_AFTER, session.getId(), Map.of(
                                "tool", call.name(), "result", content, "stubLoaded", true));
                        answer = content;
                        continue;
                    }

                    // Check if this tool requires user approval before execution
                    InteractionHandler handler = request.interactionHandler();
                    boolean needsApproval = requiresApproval(call.name());
                    if (needsApproval) {
                        if (handler == null) {
                            String policy = definition.getHeadlessApprovalPolicy();
                            if ("allow".equalsIgnoreCase(policy)) {
                                LOG.info("tool requires approval but no handler available (headless mode), " +
                                        "policy=allow, proceeding. tool={} sessionId={}",
                                        call.name(), session.getId());
                            } else {
                                LOG.warn("tool requires approval but no handler available (headless mode), " +
                                        "policy=deny, blocking execution. tool={} sessionId={}",
                                        call.name(), session.getId());
                                String content = "Headless mode: tool '" + call.name()
                                        + "' requires approval but no interaction handler is available. "
                                        + "Execution blocked (policy=deny).";
                                stepResults.add(call.name() + "\n" + content);
                                messages.add(Message.tool(call.id(), call.name(), content));
                                publish(TOPIC_TOOL_AFTER, session.getId(),
                                        Map.of("tool", call.name(), "result", content,
                                                "denied", true, "reason", "headless-deny"));
                                toolUsed = true;
                                hadError = true;
                                answer = content;
                                continue;
                            }
                        } else {
                            String desc = formatToolCall(call.name(), arguments);
                            LOG.info("requesting user approval for tool={} desc='{}' sessionId={}",
                                    call.name(), desc, session.getId());
                            publish(TOPIC_INTERACTION, session.getId(), Map.of(
                                    "type", "approval", "tool", call.name(), "description", desc));
                            boolean approved = handler.confirm("工具执行授权",
                                    "即将执行工具: " + call.name() + "\n" + desc);
                            LOG.info("tool approval result tool={} approved={} sessionId={}",
                                    call.name(), approved, session.getId());
                            if (!approved) {
                                String content = "用户拒绝了工具执行: " + call.name();
                                LOG.info("tool execution denied by user tool={} sessionId={}",
                                        call.name(), session.getId());
                                stepResults.add(call.name() + "\n" + content);
                                messages.add(Message.tool(call.id(), call.name(), content));
                                publish(TOPIC_TOOL_AFTER, session.getId(),
                                        Map.of("tool", call.name(), "result", content, "denied", true));
                                answer = content;
                                continue;
                            }
                        }
                    } else {
                        LOG.debug("tool does not require approval, executing directly. tool={} sessionId={}",
                                call.name(), session.getId());
                    }

                    readyCalls.add(new ReadyCall(call, arguments, params));
                }

                // --- Phase 2: execute ready tool calls in parallel ---
                if (readyCalls.size() == 1) {
                    // Single tool: execute directly, no thread overhead
                    ReadyCall rc = readyCalls.get(0);
                    ActionResult action = actionExecutor.execute(
                            new PlanStep(steps, "tool", rc.call.name(), rc.params),
                            new ExecutionContext(session.getId(), messages, descriptors, toolInvoker, model,
                                    effectiveScope, sandboxAttrs, toolPermission));
                    collectToolResult(rc.call, action, stepResults, messages, session.getId());
                    toolUsed = true;
                    hadError = hadError || !action.success();
                    answer = action.success() ? action.output() : "ERROR: " + action.output();
                } else if (readyCalls.size() > 1) {
                    LOG.info("executing {} tool calls in parallel. sessionId={} step={}",
                            readyCalls.size(), session.getId(), steps);
                    List<CompletableFuture<ActionResult>> futures = new ArrayList<>();
                    for (ReadyCall rc : readyCalls) {
                        final PlanStep planStep = new PlanStep(steps, "tool", rc.call.name(), rc.params);
                        final ExecutionContext ctx = new ExecutionContext(
                                session.getId(), messages, descriptors, toolInvoker, model,
                                effectiveScope, sandboxAttrs, toolPermission);
                        futures.add(CompletableFuture.supplyAsync(
                                () -> actionExecutor.execute(planStep, ctx), toolExecutor));
                    }
                    // Wait for all and collect results in original order
                    for (int i = 0; i < readyCalls.size(); i++) {
                        try {
                            ActionResult action = futures.get(i).join();
                            collectToolResult(readyCalls.get(i).call, action, stepResults, messages, session.getId());
                            toolUsed = true;
                            hadError = hadError || !action.success();
                            answer = action.success() ? action.output() : "ERROR: " + action.output();
                        } catch (Exception e) {
                            ToolCall call = readyCalls.get(i).call;
                            LOG.error("parallel tool execution failed. tool={} sessionId={}",
                                    call.name(), session.getId(), e);
                            String content = "ERROR: 工具执行异常: " + e.getMessage();
                            stepResults.add(call.name() + "\n" + content);
                            messages.add(Message.tool(call.id(), call.name(), content));
                            publish(TOPIC_TOOL_AFTER, session.getId(),
                                    Map.of("tool", call.name(), "result", content));
                            toolUsed = true;
                            hadError = true;
                            answer = content;
                        }
                    }
                }

                // Stall detection (no_progress exit): if the last stallLimit steps produced
                // identical tool results, the task is not progressing — exit the loop early
                // instead of burning the remaining step budget.
                if (stallLimit > 0 && !stepResults.isEmpty()) {
                    String signature = String.join("\n--\n", stepResults);
                    recentToolSignatures.addLast(signature);
                    if (recentToolSignatures.size() > stallLimit) {
                        recentToolSignatures.pollFirst();
                    }
                    if (recentToolSignatures.size() >= stallLimit
                            && recentToolSignatures.stream().allMatch(s -> s.equals(signature))) {
                        LOG.warn("no progress detected: last {} steps returned identical tool results, "
                                        + "exiting loop early. sessionId={} steps={}",
                                stallLimit, session.getId(), steps);
                        finishReason = "no_progress";
                        break;
                    }
                }
                finishReason = "tool_calls";
                continue;
            }

            answer = response.content();
            if (steps == 1 && budget != null && budget.candidates() > 1 && answer != null) {
                answer = selectCandidates(session.getId(), model, messages, specs, modelOptions,
                        answer, budget);
            }
            finishReason = response.finishReason() == null ? "stop" : response.finishReason();
            messages.add(Message.assistant(answer, List.of()));

            if (logicEngine != null) {
                ScoreResult score = logicEngine.score(new ScoreRequest(
                        request.input(), intent, answer, toolUsed, hadError, steps));
                LoopDecision decision = logicEngine.decide(new LoopState(
                        steps, maxSteps, intent, false, score.score(), logicEngine.threshold(), hadError));
                publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                        "stage", "loop",
                        "step", steps,
                        "score", score.score(),
                        "threshold", logicEngine.threshold(),
                        "continue", decision.continueLoop(),
                        "reason", decision.reason(),
                        "signals", score.signals()));
                int maxRevisions = budget == null ? 0 : budget.maxRevisions();
                if (verifier != null) {
                    VerificationReport report = verifier.verify(new VerificationRequest(
                            request.input(), intent, answer, toolUsed, hadError, steps));
                    publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                            "stage", "verify",
                            "passed", report.passed(),
                            "reason", report.reason(),
                            "evidence", report.evidence()));
                    if (!report.passed() && revisions < maxRevisions) {
                        revisions++;
                        messages.add(Message.system("Verification failed: " + report.reason()
                                + ". Revise the answer and address the evidence "
                                + report.evidence() + "."));
                        continue;
                    }
                    if (!report.passed()) {
                        verificationFailed = true;
                    }
                }
                if (!decision.continueLoop()) {
                    break;
                }
                messages.add(Message.system("Previous answer scored " + String.format("%.2f", score.score())
                        + " (" + score.reason() + "). Improve it and be more precise."));
                continue;
            }

            Reflection reflection = reflector.decide(
                    new ReflectionContext(session.getId(), response, steps, maxSteps));
            if (reflection.done()) {
                if (reflection.finalAnswer() != null) {
                    answer = reflection.finalAnswer();
                }
                break;
            }
        }

        if (answer == null) {
            answer = "已达到最大步数，未得到最终回复";
            finishReason = "max_steps";
        } else if (steps >= maxSteps && "tool_calls".equals(finishReason)) {
            finishReason = "max_steps";
        }
        if (verificationFailed) {
            finishReason = "verification_failed";
        }

        LOG.info("session usage summary sessionId={} {}", session.getId(), usageLedger.snapshot());
        persist(session, request.input(), answer);
        publish(TOPIC_SESSION_END, session.getId(), answer);

        // Auto fact extraction: after session end, extract semantic facts from the conversation
        // and write them to the memory store so they persist across sessions.
        if (definition.isAutoFactExtraction() && factExtractor != null && memoryStore != null
                && answer != null && !answer.isBlank()) {
            try {
                List<SemanticFact> facts = factExtractor.extract(
                        session.getId(), effectiveScope, request.input(), answer);
                if (!facts.isEmpty()) {
                    int written = 0;
                    for (SemanticFact fact : facts) {
                        memoryStore.writeFact(fact);
                        written++;
                    }
                    LOG.info("auto fact extraction: {} facts written to memory. sessionId={}",
                            written, session.getId());
                    publish(TOPIC_LOGIC_DECISION, session.getId(), Map.of(
                            "stage", "fact_extraction", "factsWritten", written));
                }
            } catch (Exception e) {
                LOG.warn("auto fact extraction failed. sessionId={}", session.getId(), e);
            }
        }

        return new AgentResponse(session.getId(), answer, messages, steps, finishReason);
    }

    /**
     * Plan-driven execution: iterates over Plan steps sequentially instead of relying solely
     * on the model's function calling. Each step type is handled differently:
     * <ul>
     *   <li>"think" — calls the model for intermediate reasoning, appends result to context</li>
     *   <li>"tool" — calls the model with tool specs, executes returned tool calls, appends results</li>
     *   <li>"respond" — calls the model for the final answer</li>
     * </ul>
     * This mode gives the Plan real control over execution flow, not just serving as a prompt hint.
     */
    @SuppressWarnings("unchecked")
    private AgentResponse executePlanDriven(
            AgentSession session, AgentRequest request, Plan plan, List<Message> messages,
            List<ToolDescriptor> descriptors, List<ToolSpec> specs, ChatModel model,
            ModelOptions modelOptions, Intent intent, String effectiveScope,
            Map<String, Object> sandboxAttrs, ToolPermission toolPermission,
            SessionUsageLedger usageLedger, long runStartNanos, long totalTimeoutSeconds) {

        int steps = 0;
        String answer = null;
        String finishReason = "stop";
        boolean toolUsed = false;
        boolean hadError = false;

        for (PlanStep planStep : plan.steps()) {
            // Global time budget check
            if (totalTimeoutSeconds > 0
                    && (System.nanoTime() - runStartNanos) / 1_000_000_000L >= totalTimeoutSeconds) {
                answer = answer == null ? "已达到全局时间预算，未得到最终回复" : answer;
                finishReason = "timeout_budget";
                break;
            }
            steps++;
            publish(TOPIC_BEFORE_MODEL_CALL, session.getId(), Map.of("step", steps, "planStep", planStep.type()));
            LOG.info("plan-driven step {}/{} type={} desc='{}' sessionId={}",
                    steps, plan.steps().size(), planStep.type(), planStep.description(), session.getId());

            ChatResponse response = callModelWithRetry(model, ChatRequest.builder()
                    .messages(messages)
                    .tools(switch (planStep.type()) {
                        case "tool" -> specs;
                        default -> List.of(); // "think" and "respond" don't expose tools
                    })
                    .model(modelOptions.model())
                    .temperature(modelOptions.temperature())
                    .maxTokens(modelOptions.maxTokens())
                    .build(), session.getId(), steps);

            if (response == null) {
                ChatModel fallback = resolveFallbackModel(model);
                if (fallback != null && timeBudgetRemains(runStartNanos, totalTimeoutSeconds)) {
                    model = fallback;
                    response = callModelWithRetry(model, ChatRequest.builder()
                            .messages(messages)
                            .tools(switch (planStep.type()) {
                                case "tool" -> specs;
                                default -> List.of();
                            })
                            .model(modelOptions.model())
                            .temperature(modelOptions.temperature())
                            .maxTokens(modelOptions.maxTokens())
                            .build(), session.getId(), steps);
                }
                if (response == null) {
                    answer = "模型调用失败（已按策略重试），本次运行结束";
                    finishReason = "model_error";
                    break;
                }
            }
            publish(TOPIC_AFTER_MODEL_CALL, session.getId(), response);
            usageLedger.record(response.usage());
            publish("cache.usage", session.getId(), usageLedger.snapshot());

            if (response.hasToolCalls() && "tool".equals(planStep.type())) {
                // Execute tool calls (reuses the same parallel execution logic)
                messages.add(Message.assistant(response.content(), response.toolCalls()));
                List<String> stepResults = new ArrayList<>();
                record ReadyCall(ToolCall call, Map<String, Object> arguments, Map<String, Object> params) {}
                List<ReadyCall> readyCalls = new ArrayList<>();

                for (ToolCall call : response.toolCalls()) {
                    ParsedArguments parsed = parseArguments(call.arguments());
                    if (parsed.error() != null) {
                        String content = "ERROR: 工具参数不是合法 JSON: " + parsed.error();
                        toolUsed = true;
                        hadError = true;
                        stepResults.add(call.name() + "\n" + content);
                        messages.add(Message.tool(call.id(), call.name(), content));
                        publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                        continue;
                    }
                    boolean permitted = descriptors.stream()
                            .anyMatch(d -> d.name().equals(call.name()));
                    if (!permitted) {
                        String content = "ERROR: Tool '" + call.name() + "' is not enabled";
                        stepResults.add(call.name() + "\n" + content);
                        messages.add(Message.tool(call.id(), call.name(), content));
                        publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                        continue;
                    }
                    InteractionHandler handler = request.interactionHandler();
                    if (requiresApproval(call.name()) && handler != null) {
                        String desc = formatToolCall(call.name(), parsed.arguments());
                        if (!handler.confirm("工具执行授权", "即将执行: " + call.name() + "\n" + desc)) {
                            String content = "用户拒绝了工具执行: " + call.name();
                            stepResults.add(call.name() + "\n" + content);
                            messages.add(Message.tool(call.id(), call.name(), content));
                            publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                            continue;
                        }
                    }
                    Map<String, Object> params = new LinkedHashMap<>();
                    params.put("tool", call.name());
                    params.put("arguments", parsed.arguments());
                    readyCalls.add(new ReadyCall(call, parsed.arguments(), params));
                }

                // Execute ready calls (single = direct, multiple = parallel)
                if (readyCalls.size() == 1) {
                    ReadyCall rc = readyCalls.get(0);
                    ActionResult action = actionExecutor.execute(
                            new PlanStep(steps, "tool", rc.call.name(), rc.params),
                            new ExecutionContext(session.getId(), messages, descriptors, toolInvoker, model,
                                    effectiveScope, sandboxAttrs, toolPermission));
                    collectToolResult(rc.call, action, stepResults, messages, session.getId());
                    toolUsed = true;
                    hadError = hadError || !action.success();
                    answer = action.success() ? action.output() : "ERROR: " + action.output();
                } else if (readyCalls.size() > 1) {
                    List<CompletableFuture<ActionResult>> futures = new ArrayList<>();
                    for (ReadyCall rc : readyCalls) {
                        final PlanStep ps = new PlanStep(steps, "tool", rc.call.name(), rc.params);
                        final ExecutionContext ctx = new ExecutionContext(
                                session.getId(), messages, descriptors, toolInvoker, model,
                                effectiveScope, sandboxAttrs, toolPermission);
                        futures.add(CompletableFuture.supplyAsync(
                                () -> actionExecutor.execute(ps, ctx), toolExecutor));
                    }
                    for (int i = 0; i < readyCalls.size(); i++) {
                        try {
                            ActionResult action = futures.get(i).join();
                            collectToolResult(readyCalls.get(i).call, action, stepResults, messages, session.getId());
                            toolUsed = true;
                            hadError = hadError || !action.success();
                            answer = action.success() ? action.output() : "ERROR: " + action.output();
                        } catch (Exception e) {
                            ToolCall call = readyCalls.get(i).call;
                            String content = "ERROR: 工具执行异常: " + e.getMessage();
                            stepResults.add(call.name() + "\n" + content);
                            messages.add(Message.tool(call.id(), call.name(), content));
                            publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                            hadError = true;
                        }
                    }
                }
                continue;
            }

            // "think" and "respond" steps: the model's text output is the result
            String stepOutput = response.content();
            if (stepOutput == null || stepOutput.isBlank()) {
                stepOutput = "[步骤 " + planStep.type() + " 未产生输出]";
            }
            if ("respond".equals(planStep.type())) {
                answer = stepOutput;
                finishReason = response.finishReason() == null ? "stop" : response.finishReason();
                messages.add(Message.assistant(answer, List.of()));
            } else {
                // "think" step: append as system context for subsequent steps
                messages.add(Message.system("思考步骤: " + stepOutput));
                answer = stepOutput;
            }
        }

        if (answer == null) {
            answer = "计划执行完毕，未得到最终回复";
            finishReason = "plan_incomplete";
        }

        LOG.info("session usage summary sessionId={} {}", session.getId(), usageLedger.snapshot());
        persist(session, request.input(), answer);
        publish(TOPIC_SESSION_END, session.getId(), answer);

        // Auto fact extraction in plan-driven mode too
        if (definition.isAutoFactExtraction() && factExtractor != null && memoryStore != null
                && answer != null && !answer.isBlank()) {
            try {
                List<SemanticFact> facts = factExtractor.extract(
                        session.getId(), effectiveScope, request.input(), answer);
                if (!facts.isEmpty()) {
                    for (SemanticFact fact : facts) {
                        memoryStore.writeFact(fact);
                    }
                    LOG.info("auto fact extraction: {} facts written. sessionId={}",
                            facts.size(), session.getId());
                }
            } catch (Exception e) {
                LOG.warn("auto fact extraction failed. sessionId={}", session.getId(), e);
            }
        }

        return new AgentResponse(session.getId(), answer, messages, steps, finishReason);
    }

    private String selectCandidates(String sessionId, ChatModel model, List<Message> messages,
            List<ToolSpec> specs, ModelOptions options, String first, ExecutionBudget budget) {
        List<String> candidates = new ArrayList<>();
        candidates.add(first);
        for (int i = 1; i < budget.candidates(); i++) {
            ChatResponse extra = model.chat(ChatRequest.builder()
                    .messages(messages)
                    .tools(specs)
                    .model(options.model())
                    .temperature(options.temperature())
                    .maxTokens(options.maxTokens())
                    .build());
            if (extra.hasToolCalls()) {
                break;
            }
            candidates.add(extra.content() == null ? "" : extra.content());
        }
        if (candidates.size() == 1) {
            return first;
        }
        String selected = answerSelector == null ? first : answerSelector.select(candidates);
        publish(TOPIC_LOGIC_DECISION, sessionId, Map.of(
                "stage", "selection",
                "candidates", candidates,
                "selected", selected == null ? "" : selected));
        return selected == null || selected.isBlank() ? first : selected;
    }

    private int estimateTokens(List<Message> messages) {
        int chars = 0;
        for (Message message : messages) {
            if (message.content() != null) {
                chars += message.content().length();
            }
        }
        return Math.max(1, chars / 4);
    }

    private Set<String> toolNames(List<ToolDescriptor> descriptors) {
        Set<String> names = new LinkedHashSet<>();
        for (ToolDescriptor descriptor : descriptors) {
            names.add(descriptor.name());
        }
        return names;
    }

    /**
     * Checks whether a tool requires per-invocation user approval by looking up the tool's
     * {@link io.jam.tool.ToolUi#requiresApproval()} declaration.
     */
    private boolean requiresApproval(String toolName) {
        if (toolInvoker == null) {
            return false;
        }
        for (Tool tool : toolInvoker.tools()) {
            if (tool.descriptor().name().equals(toolName)) {
                return tool.ui() != null && tool.ui().requiresApproval();
            }
        }
        return false;
    }

    /**
     * Formats a tool call for display in the confirmation dialog.
     */
    private String formatToolCall(String toolName, Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return toolName;
        }
        StringBuilder sb = new StringBuilder(toolName).append("(");
        boolean first = true;
        for (Map.Entry<String, Object> entry : arguments.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            sb.append(entry.getKey()).append("=").append(entry.getValue());
            first = false;
        }
        sb.append(")");
        return sb.toString();
    }

    private void appendPlan(List<Message> messages, Plan plan) {
        if (plan == null || plan.steps().isEmpty()) {
            return;
        }
        StringBuilder text = new StringBuilder("Plan:");
        for (PlanStep step : plan.steps()) {
            text.append(" (").append(step.index() + 1).append(") ")
                    .append(step.type()).append(": ").append(step.description());
        }
        if (!messages.isEmpty() && messages.get(0).role() == Role.SYSTEM) {
            messages.set(0, Message.system(messages.get(0).content() + "\n" + text));
        } else {
            messages.add(0, Message.system(text.toString()));
        }
    }

    private void persist(AgentSession session, String input, String answer) {
        session.getHistory().add(Message.user(input));
        session.getHistory().add(Message.assistant(answer, List.of()));
        if (memoryStore == null) {
            return;
        }
        memoryStore.append(new MemoryRecord(UUID.randomUUID().toString(), session.getId(),
                "user", input, System.currentTimeMillis(), Map.of()));
        memoryStore.append(new MemoryRecord(UUID.randomUUID().toString(), session.getId(),
                "assistant", answer, System.currentTimeMillis(), Map.of()));
    }

    /** Result of parsing tool-call arguments: either the parsed map or the parse error text. */
    private record ParsedArguments(Map<String, Object> arguments, String error) {
    }

    @Override
    public void destroy() {
        toolExecutor.shutdownNow();
    }

    private static final int MODEL_MAX_ATTEMPTS = 3;
    private static final long MODEL_RETRY_BASE_DELAY_MS = 500;
    private static final long MODEL_RETRY_MAX_DELAY_MS = 8000;
    private static final double MODEL_RETRY_JITTER = 0.3;

    /**
     * Calls the model with bounded retries. Transient failures (connection reset, 502/503,
     * rate limit 429, timeouts) are retried with exponential backoff + jitter; permanent
     * failures are not retried. Returns null when all attempts failed — the caller exits
     * the loop with finishReason "model_error" instead of throwing.
     */
    private ChatResponse callModelWithRetry(ChatModel model, ChatRequest request,
            String sessionId, int step) {
        for (int attempt = 1; attempt <= MODEL_MAX_ATTEMPTS; attempt++) {
            try {
                return model.chat(request);
            } catch (Exception e) {
                boolean transientError = isTransientError(e);
                LOG.warn("model call failed attempt={}/{} transient={} step={} sessionId={} error={}",
                        attempt, MODEL_MAX_ATTEMPTS, transientError, step, sessionId, e.toString());
                if (!transientError || attempt >= MODEL_MAX_ATTEMPTS) {
                    publish("model_error", sessionId, Map.of(
                            "step", step, "attempt", attempt,
                            "transient", transientError, "error", e.toString()));
                    return null;
                }
                long delayMs = retryDelayMs(attempt);
                publish("model_retry", sessionId, Map.of(
                        "step", step, "attempt", attempt,
                        "error", e.toString(), "delayMs", delayMs));
                sleep(delayMs);
            }
        }
        return null;
    }

    /**
     * Builds the tool specs sent to the model. When the tool count exceeds the stub threshold,
     * tools beyond it are advertised as stubs (short description, empty schema) so the static
     * prefix stays small; full schemas are injected lazily on first call (ch05).
     */
    private List<ToolSpec> buildSpecs(List<ToolDescriptor> descriptors, int stubThreshold,
            Set<String> stubbedOut) {
        List<ToolSpec> specs = new ArrayList<>();
        int fullCount = stubThreshold <= 0 ? descriptors.size()
                : Math.min(stubThreshold, descriptors.size());
        for (int i = 0; i < descriptors.size(); i++) {
            ToolDescriptor descriptor = descriptors.get(i);
            if (i < fullCount) {
                specs.add(ToolSpec.of(descriptor.name(), descriptor.description(),
                        descriptor.parametersJson()));
            } else {
                stubbedOut.add(descriptor.name());
                specs.add(ToolSpec.of(descriptor.name(), stubDescription(descriptor.description()),
                        "{\"type\":\"object\",\"properties\":{}}"));
            }
        }
        return specs;
    }

    private String stubDescription(String description) {
        if (description == null || description.isBlank()) {
            return "";
        }
        String firstLine = description.split("\\R")[0].trim();
        return firstLine.length() > 60 ? firstLine.substring(0, 60) : firstLine;
    }

    /**
     * Externalize an over-long tool result (ch04 partition_prune): the full text goes into
     * the long-term memory store, the context keeps a truncated head plus a recall pointer.
     * Naive truncation would lose the tail permanently; the pointer keeps it recallable.
     */
    private String externalizeLongResult(String sessionId, String toolName, String content) {
        int maxChars = definition.getToolResultMaxChars();
        if (maxChars <= 0 || content == null || content.length() <= maxChars || memoryStore == null) {
            return content;
        }
        memoryStore.append(new MemoryRecord(UUID.randomUUID().toString(), sessionId,
                "tool", "工具 " + toolName + " 的完整输出：\n" + content,
                System.currentTimeMillis(), Map.of("tool", toolName, "externalized", "true")));
        LOG.info("tool result externalized to memory store. tool={} sessionId={} originalChars={} kept={}",
                toolName, sessionId, content.length(), maxChars);
        return content.substring(0, maxChars)
                + "\n\n<system-reminder>该工具结果共 " + content.length()
                + " 字符，为控制上下文长度已截断，完整内容已存入长期记忆。"
                + "调用 memory_search 工具（关键词如 \"" + toolName + "\"）可取回。</system-reminder>";
    }

    /** Finds the index of the last USER-role message in the list, or -1 if none. */
    private int findLastUserIndex(List<Message> messages) {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if (messages.get(i).role() == Role.USER) {
                return i;
            }
        }
        return -1;
    }

    /** Collects a tool execution result into step results, messages and event bus. */
    private void collectToolResult(ToolCall call, ActionResult action,
            List<String> stepResults, List<Message> messages, String sessionId) {
        LOG.debug("tool executed name={} sessionId={} success={}",
                call.name(), sessionId, action.success());
        String content = action.success() ? action.output() : "ERROR: " + action.output();
        content = externalizeLongResult(sessionId, call.name(), content);
        stepResults.add(call.name() + "\n" + content);
        messages.add(Message.tool(call.id(), call.name(), content));
        publish(TOPIC_TOOL_AFTER, sessionId, Map.of("tool", call.name(), "result", content));
    }

    /** Fallback tier lookup: configured, present in the models map, and not the current model. */
    private ChatModel resolveFallbackModel(ChatModel current) {
        if (fallbackModel == null || fallbackModel.isBlank()) {
            return null;
        }
        ChatModel candidate = models.get(fallbackModel);
        return candidate == null || candidate == current ? null : candidate;
    }

    /** Degradation budget gate: allow it only when the global time budget has not run out. */
    private boolean timeBudgetRemains(long runStartNanos, long totalTimeoutSeconds) {
        if (totalTimeoutSeconds <= 0) {
            return true;
        }
        return (System.nanoTime() - runStartNanos) / 1_000_000_000L < totalTimeoutSeconds;
    }

    /** Transient = worth retrying: network reset/timeout, 502/503, rate limit 429. */
    private boolean isTransientError(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.SocketTimeoutException
                    || t instanceof java.net.ConnectException) {
                return true;
            }
            String msg = t.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase();
                if (lower.contains("timed out") || lower.contains("timeout")
                        || lower.contains("connection reset") || lower.contains("429")
                        || lower.contains("502") || lower.contains("503")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Exponential backoff with jitter: raw = base * 2^(attempt-1) capped at max, shrunk by up to 30%. */
    private long retryDelayMs(int attempt) {
        long raw = Math.min(MODEL_RETRY_MAX_DELAY_MS, MODEL_RETRY_BASE_DELAY_MS * (1L << (attempt - 1)));
        return (long) (raw * (1 - MODEL_RETRY_JITTER * java.util.concurrent.ThreadLocalRandom.current().nextDouble()));
    }

    private void sleep(long delayMs) {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    private ParsedArguments parseArguments(String json) {
        if (json == null || json.isBlank()) {
            return new ParsedArguments(Map.of(), null);
        }
        try {
            return new ParsedArguments(mapper.readValue(json, new TypeReference<Map<String, Object>>() {
            }), null);
        } catch (Exception e) {
            String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new ParsedArguments(null, detail);
        }
    }

    private void publish(String topic, String sessionId, Object payload) {
        if (eventBus == null) {
            return;
        }
        try {
            eventBus.publish(AgentEvent.of(topic, sessionId, payload));
        } catch (Exception e) {
            LOG.warn("Failed to publish event {}", topic, e);
        }
    }
}
