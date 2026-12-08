package io.jam.orchestrator.plan;

import java.util.List;

/**
 * Result of plan validation.
 */
public record PlanValidation(boolean valid, List<String> errors) {

    public PlanValidation {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public static PlanValidation ok() {
        return new PlanValidation(true, List.of());
    }

    public static PlanValidation failed(List<String> errors) {
        return new PlanValidation(false, errors);
    }
}
