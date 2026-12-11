package io.jam.logic.loop;

/**
 * Adaptive loop policy: tracks consecutive errors as a circuit breaker and provides
 * step-aware strategy hints in the decision reason to guide the model toward recovery.
 */
public class AdaptiveLoopController implements LoopController {

    private int consecutiveErrors = 0;

    @Override
    public LoopDecision decide(LoopState state) {
        if (state.step() >= state.maxSteps()) {
            return LoopDecision.stop("max steps reached");
        }
        if (state.hasToolCalls()) {
            return LoopDecision.proceed("tool calls pending");
        }
        if (state.error()) {
            consecutiveErrors++;
            if (consecutiveErrors >= 3) {
                return LoopDecision.stop("too many consecutive errors, giving up");
            }
            if (consecutiveErrors == 2) {
                return LoopDecision.proceed(
                        "retry with different approach — consider rephrasing the query or using a different tool");
            }
            return LoopDecision.proceed("previous step failed, retry");
        }
        consecutiveErrors = 0;
        if (state.score() < state.threshold()) {
            if (state.step() <= 2) {
                return LoopDecision.proceed("score " + state.score() + " below threshold " + state.threshold()
                        + " — try using tools to gather more information");
            }
            if (state.step() < state.maxSteps() - 2) {
                return LoopDecision.proceed("score " + state.score() + " below threshold " + state.threshold()
                        + " — consider reformulating the approach");
            }
            return LoopDecision.proceed("score " + state.score() + " below threshold " + state.threshold()
                    + " — final attempt, be concise");
        }
        return LoopDecision.stop("answer accepted with score " + state.score());
    }
}
