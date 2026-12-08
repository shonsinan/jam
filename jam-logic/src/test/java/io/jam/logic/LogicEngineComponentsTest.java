package io.jam.logic;

import io.jam.logic.context.ContextRequest;
import io.jam.logic.context.DefaultContextManager;
import io.jam.logic.context.ManagedContext;
import io.jam.logic.intent.Intent;
import io.jam.logic.intent.IntentResult;
import io.jam.logic.intent.RuleIntentClassifier;
import io.jam.logic.loop.DefaultLoopController;
import io.jam.logic.loop.LoopDecision;
import io.jam.logic.loop.LoopState;
import io.jam.logic.rule.DefaultTaskRuleEngine;
import io.jam.logic.rule.TaskContext;
import io.jam.logic.rule.TaskDecision;
import io.jam.logic.score.DefaultAnswerScorer;
import io.jam.logic.score.ScoreRequest;
import io.jam.logic.score.ScoreResult;
import io.jam.memory.MemoryRecord;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogicEngineComponentsTest {

    @Test
    void classifiesArithmeticAsToolTask() {
        IntentResult result = new RuleIntentClassifier().classify("请帮我算 12*8");
        assertEquals(Intent.TOOL_TASK, result.intent());
        assertEquals("12*8", result.entities().get("expression"));
    }

    @Test
    void classifiesWeatherWithCityEntity() {
        IntentResult result = new RuleIntentClassifier().classify("北京天气怎么样");
        assertEquals(Intent.TOOL_TASK, result.intent());
        assertEquals("北京", result.entities().get("city"));
    }

    @Test
    void deniesToolTaskWhenNoToolIsAvailable() {
        TaskDecision decision = new DefaultTaskRuleEngine().evaluate(
                new TaskContext(Intent.TOOL_TASK, "12*8", 8, Set.of(), 0));
        assertFalse(decision.allowed());
    }

    @Test
    void scorerRewardsToolEvidence() {
        DefaultAnswerScorer scorer = new DefaultAnswerScorer();
        ScoreResult withTool = scorer.score(new ScoreRequest("12*8", Intent.TOOL_TASK, "96", true, false, 1));
        ScoreResult withoutTool = scorer.score(new ScoreRequest("12*8", Intent.TOOL_TASK, "96", false, false, 1));
        assertTrue(withTool.score() > withoutTool.score());
    }

    @Test
    void loopStopsAtStepBudget() {
        LoopDecision decision = new DefaultLoopController().decide(
                new LoopState(8, 8, Intent.QUESTION, false, 0.9, 0.5, false));
        assertFalse(decision.continueLoop());
    }

    @Test
    void contextManagerTrimsOldMemories() {
        List<MemoryRecord> memories = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            memories.add(new MemoryRecord("id-" + i, "s", "user", "memory-" + i,
                    System.currentTimeMillis(), Map.of()));
        }
        ManagedContext context = new DefaultContextManager().prepare(
                new ContextRequest(Intent.QUESTION, "system", memories, "now", 5));
        assertTrue(context.trimmed());
        assertTrue(context.messages().size() <= 5);
    }
}
