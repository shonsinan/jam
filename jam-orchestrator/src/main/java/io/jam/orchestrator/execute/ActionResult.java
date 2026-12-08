package io.jam.orchestrator.execute;

/**
 * Result of executing one plan step.
 */
public record ActionResult(boolean success, String output) {

    public static ActionResult ok(String output) {
        return new ActionResult(true, output);
    }

    public static ActionResult error(String output) {
        return new ActionResult(false, output);
    }
}
