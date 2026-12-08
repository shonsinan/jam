package io.jam.logic.rule;

/**
 * A single task rule, e.g. safety policy, step budget or tool availability.
 */
public interface TaskRule {

    RuleVerdict evaluate(TaskContext context);
}
