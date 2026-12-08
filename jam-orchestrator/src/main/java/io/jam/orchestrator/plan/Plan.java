package io.jam.orchestrator.plan;

import java.util.List;

/**
 * Plan produced by a planner.
 */
public record Plan(String objective, List<PlanStep> steps) {

    public Plan {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
