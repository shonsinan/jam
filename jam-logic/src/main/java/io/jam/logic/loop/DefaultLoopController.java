package io.jam.logic.loop;

/**
 * Default loop policy: run tools, refine low scoring answers, stop at the step budget.
 */
public class DefaultLoopController implements LoopController {

    @Override
    public LoopDecision decide(LoopState state) {
        if (state.step() >= state.maxSteps()) {
            return LoopDecision.stop("max steps reached");
        }
        if (state.hasToolCalls()) {
            return LoopDecision.proceed("tool calls pending");
        }
        if (state.error()) {
            return LoopDecision.proceed("previous step failed, retry");
        }
        if (state.score() < state.threshold()) {
            return LoopDecision.proceed("score " + state.score() + " below threshold " + state.threshold());
        }
        return LoopDecision.stop("answer accepted with score " + state.score());
    }
}
