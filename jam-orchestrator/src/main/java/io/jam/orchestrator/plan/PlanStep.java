package io.jam.orchestrator.plan;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One planned step.
 */
public record PlanStep(int index, String type, String description, Map<String, Object> params) {

    public PlanStep {
        params = params == null
                ? Map.of()
                : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(params));
    }
}
