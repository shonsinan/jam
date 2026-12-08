package io.jam.orchestrator.reflect;

/**
 * Reflection decision.
 */
public record Reflection(boolean done, String finalAnswer, String reason) {

    public static Reflection done(String answer) {
        return new Reflection(true, answer, "final answer produced");
    }

    public static Reflection continueLoop(String reason) {
        return new Reflection(false, null, reason);
    }
}
