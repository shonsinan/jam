package io.jam.logic.execution;

/**
 * Budget for one turn: how many candidate answers to sample, max actions and max revisions.
 */
public record ExecutionBudget(ExecutionTier tier, int candidates, int maxActions, int maxRevisions) {

    public ExecutionBudget {
        candidates = Math.max(1, candidates);
        maxActions = Math.max(1, maxActions);
        maxRevisions = Math.max(0, maxRevisions);
    }
}
