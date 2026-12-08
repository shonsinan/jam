package io.jam.orchestrator.plan;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlanValidatorTest {

    @Test
    void acceptsWellFormedPlan() {
        Plan plan = new Plan("answer the question", List.of(
                new PlanStep(0, "calculator", "compute", Map.of()),
                new PlanStep(1, "respond", "reply", Map.of())));

        PlanValidation result = PlanValidator.validate(plan, Set.of("calculator"));

        assertTrue(result.valid(), () -> "unexpected errors: " + result.errors());
    }

    @Test
    void rejectsBlankObjectiveAndEmptySteps() {
        assertFalse(PlanValidator.validate(new Plan(" ", List.of(
                new PlanStep(0, "respond", "reply", Map.of()))), Set.of()).valid());
        assertFalse(PlanValidator.validate(new Plan("objective", List.of()), Set.of()).valid());
    }

    @Test
    void rejectsUnknownToolAndNonContiguousIndex() {
        Plan plan = new Plan("objective", List.of(
                new PlanStep(1, "missing_tool", "step", Map.of())));

        PlanValidation result = PlanValidator.validate(plan, Set.of("calculator"));

        assertFalse(result.valid());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("unknown tool")));
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("should be 0")));
    }

    @Test
    void rejectsBlankStepDescription() {
        Plan plan = new Plan("objective", List.of(
                new PlanStep(0, "respond", " ", Map.of())));

        assertFalse(PlanValidator.validate(plan, Set.of()).valid());
    }

    @Test
    void rejectsNullPlan() {
        assertFalse(PlanValidator.validate(null, Set.of()).valid());
    }
}
