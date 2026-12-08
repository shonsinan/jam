package io.jam.logic.loop;

/**
 * Whether to keep thinking or to stop with the current answer.
 */
public record LoopDecision(boolean continueLoop, String reason) {

    public static LoopDecision stop(String reason) {
        return new LoopDecision(false, reason);
    }

    public static LoopDecision proceed(String reason) {
        return new LoopDecision(true, reason);
    }
}
