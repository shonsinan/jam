package io.jam.logic.execution;

import io.jam.logic.intent.Intent;

import java.util.List;
import java.util.Locale;

/**
 * Tiered execution policy. Tool tasks stay on a single trajectory (sampling and self-check hurt
 * function calling); reasoning-heavy tasks get more candidates. {@code mode=single} disables
 * best-of-N while keeping the revision budget.
 */
public class DefaultExecutionPolicy implements ExecutionPolicy {

    private static final List<String> HARD_KEYWORDS = List.of(
            "推理", "证明", "设计", "规划", "分析", "比较", "算法", "架构", "方案",
            "prove", "reason", "design", "plan", "architect", "compare", "algorithm");

    private final String mode;
    private final int maxActions;
    private final int maxRevisions;
    private final int easyCandidates;
    private final int mediumCandidates;
    private final int hardCandidates;
    private final int maxCandidates;

    public DefaultExecutionPolicy(String mode, int maxActions, int maxRevisions,
            int easyCandidates, int mediumCandidates, int hardCandidates, int maxCandidates) {
        this.mode = mode == null || mode.isBlank() ? "auto" : mode;
        this.maxActions = Math.max(1, maxActions);
        this.maxRevisions = Math.max(0, maxRevisions);
        this.easyCandidates = Math.max(1, easyCandidates);
        this.mediumCandidates = Math.max(1, mediumCandidates);
        this.hardCandidates = Math.max(1, hardCandidates);
        this.maxCandidates = Math.max(1, maxCandidates);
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
