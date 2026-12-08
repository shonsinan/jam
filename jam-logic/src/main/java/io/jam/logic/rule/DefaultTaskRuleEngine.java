package io.jam.logic.rule;

import io.jam.logic.intent.Intent;

import java.util.ArrayList;
import java.util.List;

/**
 * Default rule engine with input, tool availability and step budget rules.
 */
public class DefaultTaskRuleEngine implements TaskRuleEngine {

    private static final int STEP_LIMIT = 12;

    private final List<TaskRule> rules = List.of(
            new InputRequiredRule(),
            new ToolAvailabilityRule(),
            new StepBudgetRule());

    @Override
    public TaskDecision evaluate(TaskContext context) {
        int maxSteps = Math.max(1, context.maxSteps());
        List<String> signals = new ArrayList<>();
        for (TaskRule rule : rules) {
            RuleVerdict verdict = rule.evaluate(context);
            if (!verdict.allowed()) {
                return TaskDecision.deny(verdict.reason(), verdict.signals());
            }
            maxSteps = Math.min(maxSteps, verdict.maxSteps());
            signals.addAll(verdict.signals());
        }
        return TaskDecision.allow(maxSteps, signals);
    }

    private static final class InputRequiredRule implements TaskRule {

        @Override
        public RuleVerdict evaluate(TaskContext context) {
            if (context.input() == null || context.input().isBlank()) {
                return RuleVerdict.deny("input must not be blank");
            }
            return RuleVerdict.allow(context.maxSteps(), "input-ok");
        }
    }

    private static final class ToolAvailabilityRule implements TaskRule {

        @Override
        public RuleVerdict evaluate(TaskContext context) {
            if (context.intent() == Intent.TOOL_TASK && context.availableTools().isEmpty()) {
                return RuleVerdict.deny("tool intent detected but no tools are available");
            }
            return RuleVerdict.allow(context.maxSteps(), "tools-ok");
        }
    }

    private static final class StepBudgetRule implements TaskRule {

        @Override
        public RuleVerdict evaluate(TaskContext context) {
            int capped = Math.min(Math.max(1, context.maxSteps()), STEP_LIMIT);
            return RuleVerdict.allow(capped, "steps=" + capped);
        }
    }
}
