package io.jam.orchestrator.plan;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Checks the structural contract of a plan: non-empty objective, contiguous indices, non-blank
 * descriptions and tool hints that exist in the current tool set.
 */
public final class PlanValidator {

    private PlanValidator() {
    }

    public static PlanValidation validate(Plan plan, Set<String> availableTools) {
        List<String> errors = new ArrayList<>();
        if (plan == null) {
            return PlanValidation.failed(List.of("plan is null"));
        }
        if (plan.objective() == null || plan.objective().isBlank()) {
            errors.add("objective is blank");
        }
        if (plan.steps().isEmpty()) {
            errors.add("plan has no steps");
            return PlanValidation.failed(errors);
        }
        for (int i = 0; i < plan.steps().size(); i++) {
            PlanStep step = plan.steps().get(i);
            if (step == null) {
                errors.add("step " + i + " is null");
                continue;
            }
            if (step.index() != i) {
                errors.add("step index " + step.index() + " should be " + i);
            }
            if (step.description() == null || step.description().isBlank()) {
                errors.add("step " + i + " has no description");
            }
            String type = step.type();
            if (type == null || type.isBlank()) {
                errors.add("step " + i + " has no type");
            } else if (availableTools != null && !availableTools.isEmpty()
                    && !"respond".equals(type) && !availableTools.contains(type)) {
                errors.add("step " + i + " uses unknown tool '" + type + "'");
            }
        }
        return errors.isEmpty() ? PlanValidation.ok() : PlanValidation.failed(errors);
    }
}
