package io.jam.logic.execution;

import io.jam.logic.intent.Intent;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Tiered execution policy. Tool tasks stay on a single trajectory (sampling and self-check hurt
 * function calling); reasoning-heavy tasks get more candidates. {@code mode=single} disables
 * best-of-N while keeping the revision budget.
 */
public class DefaultExecutionPolicy implements ExecutionPolicy {

    private static final List<String> HARD_KEYWORDS = List.of(
            "推理", "证明", "设计", "规划", "分析", "比较", "算法", "架构", "方案",
            "prove", "reason", "design", "plan", "architect", "compare", "algorithm");

    private String mode = "auto";
    private int maxActions = 10;
    private int maxRevisions = 2;
    private int easyCandidates = 1;
    private int mediumCandidates = 2;
    private int hardCandidates = 3;
    private int maxCandidates = 3;

    /** SPI no-arg constructor; call {@link #configure(Map)} before use. */
    public DefaultExecutionPolicy() {
    }

    public DefaultExecutionPolicy(String mode, int maxActions, int maxRevisions,
            int easyCandidates, int mediumCandidates, int hardCandidates, int maxCandidates) {
        configure(mode, maxActions, maxRevisions, easyCandidates, mediumCandidates, hardCandidates, maxCandidates);
    }

    /** Pulls execution parameters from the component map populated by the assembler. */
    @SuppressWarnings("unchecked")
    public void configure(Map<String, Object> components) {
        Object config = components.get("executionConfig");
        if (config instanceof Map<?, ?> exec) {
            mode = stringOr(exec, "mode", mode);
            maxActions = intOr(exec, "maxActions", maxActions);
            maxRevisions = intOr(exec, "maxRevisions", maxRevisions);
            easyCandidates = intOr(exec, "candidatesEasy", easyCandidates);
            mediumCandidates = intOr(exec, "candidatesMedium", mediumCandidates);
            hardCandidates = intOr(exec, "candidatesHard", hardCandidates);
            maxCandidates = intOr(exec, "maxCandidates", maxCandidates);
        }
    }

    private void configure(String mode, int maxActions, int maxRevisions,
            int easyCandidates, int mediumCandidates, int hardCandidates, int maxCandidates) {
        this.mode = mode == null || mode.isBlank() ? "auto" : mode;
        this.maxActions = Math.max(1, maxActions);
        this.maxRevisions = Math.max(0, maxRevisions);
        this.easyCandidates = Math.max(1, easyCandidates);
        this.mediumCandidates = Math.max(1, mediumCandidates);
        this.hardCandidates = Math.max(1, hardCandidates);
        this.maxCandidates = Math.max(1, maxCandidates);
    }

    private static String stringOr(Map<?, ?> map, String key, String fallback) {
        Object v = map.get(key);
        return v == null ? fallback : v.toString();
    }

    private static int intOr(Map<?, ?> map, String key, int fallback) {
        Object v = map.get(key);
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v != null) {
            try {
                return Integer.parseInt(v.toString());
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }

    @Override
    public ExecutionBudget resolve(Intent intent, String input, int agentMaxSteps) {
        int actions = Math.min(Math.max(1, agentMaxSteps), maxActions);
        if (intent == Intent.TOOL_TASK) {
            return new ExecutionBudget(ExecutionTier.EASY, 1, actions, 0);
        }
        ExecutionTier tier = tier(input);
        int candidates = switch (tier) {
            case EASY -> easyCandidates;
            case MEDIUM -> mediumCandidates;
            case HARD -> hardCandidates;
        };
        if ("single".equalsIgnoreCase(mode)) {
            candidates = 1;
        }
        return new ExecutionBudget(tier, Math.min(candidates, maxCandidates), actions, maxRevisions);
    }

    private ExecutionTier tier(String input) {
        String text = input == null ? "" : input.toLowerCase(Locale.ROOT);
        if (text.length() > 200 || HARD_KEYWORDS.stream().anyMatch(text::contains)) {
            return ExecutionTier.HARD;
        }
        if (text.length() < 40) {
            return ExecutionTier.EASY;
        }
        return ExecutionTier.MEDIUM;
    }
}
