package io.jam.logic;

import io.jam.common.extension.SPI;
import io.jam.logic.context.ContextRequest;
import io.jam.logic.context.ManagedContext;
import io.jam.logic.intent.IntentResult;
import io.jam.logic.loop.LoopDecision;
import io.jam.logic.loop.LoopState;
import io.jam.logic.rule.TaskContext;
import io.jam.logic.rule.TaskDecision;
import io.jam.logic.score.ScoreRequest;
import io.jam.logic.score.ScoreResult;

/**
 * The soul of the agent: intent detection, task rules, context management, loop control and answer
 * scoring composed from replaceable sub components.
 */
@SPI("default")
public interface LogicEngine {

    String name();

    double threshold();

    IntentResult classify(String input);

    TaskDecision applyRules(TaskContext context);

    ManagedContext manageContext(ContextRequest request);

    LoopDecision decide(LoopState state);

    ScoreResult score(ScoreRequest request);
}
