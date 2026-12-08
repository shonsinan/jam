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
import io.jam.memory.MemoryRecord;
import io.jam.memory.MemoryStore;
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
import io.jam.tool.Tool;
import io.jam.ui.InteractionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
    private String memoryScope = "default";
    private int residentBudget = 600;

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
        this.models = models == null ? Map.of() : Map.copyOf(models);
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

    public void setMemoryScope(String memoryScope) {
        this.memoryScope = memoryScope == null || memoryScope.isBlank() ? "default" : memoryScope;
    }

    public void setResidentBudget(int residentBudget) {
        this.residentBudget = residentBudget <= 0 ? 600 : residentBudget;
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

        List<ToolSpec> specs = descriptors.stream()
                .map(descriptor -> ToolSpec.of(descriptor.name(), descriptor.description(), descriptor.parametersJson()))
                .toList();

        int steps = 0;
        int revisions = 0;
        String answer = null;
        String finishReason = "stop";
        boolean toolUsed = false;
        boolean hadError = false;
        boolean verificationFailed = false;
        while (steps < maxSteps) {
            steps++;
            publish(TOPIC_BEFORE_MODEL_CALL, session.getId(), Map.of("step", steps));
            ChatResponse response = model.chat(ChatRequest.builder()
                    .messages(messages)
                    .tools(specs)
                    .model(modelOptions.model())
                    .temperature(modelOptions.temperature())
                    .maxTokens(modelOptions.maxTokens())
                    .build());
            publish(TOPIC_AFTER_MODEL_CALL, session.getId(), response);

            if (response.hasToolCalls()) {
                messages.add(Message.assistant(response.content(), response.toolCalls()));
                for (ToolCall call : response.toolCalls()) {
                    Map<String, Object> arguments = parseArguments(call.arguments());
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
                        messages.add(Message.tool(call.id(), call.name(), content));
                        publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                        answer = content;
                        continue;
                    }

                    // Check if this tool requires user approval before execution
                    InteractionHandler handler = request.interactionHandler();
                    boolean needsApproval = requiresApproval(call.name());
                    if (needsApproval) {
                        if (handler == null) {
                            // Headless mode: no UI to confirm. Check the configured policy.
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

                    ActionResult action = actionExecutor.execute(
                            new PlanStep(steps, "tool", call.name(), params),
                            new ExecutionContext(session.getId(), messages, descriptors, toolInvoker, model, effectiveScope, sandboxAttrs));
                    LOG.debug("tool executed name={} sessionId={} effectiveScope={} success={}",
                            call.name(), session.getId(), effectiveScope, action.success());
                    String content = action.success() ? action.output() : "ERROR: " + action.output();
                    toolUsed = true;
                    hadError = hadError || !action.success();
                    messages.add(Message.tool(call.id(), call.name(), content));
                    publish(TOPIC_TOOL_AFTER, session.getId(), Map.of("tool", call.name(), "result", content));
                    answer = content;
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

        persist(session, request.input(), answer);
        publish(TOPIC_SESSION_END, session.getId(), answer);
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

    private Map<String, Object> parseArguments(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            return mapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            LOG.warn("Failed to parse tool arguments: {}", json, e);
            return Map.of();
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
