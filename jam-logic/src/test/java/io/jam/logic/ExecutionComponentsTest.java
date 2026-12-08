package io.jam.logic;

import io.jam.logic.execution.DefaultExecutionPolicy;
import io.jam.logic.execution.ExecutionBudget;
import io.jam.logic.execution.ExecutionTier;
import io.jam.logic.execution.VoteAnswerSelector;
import io.jam.logic.intent.Intent;
import io.jam.logic.verify.DefaultVerifier;
import io.jam.logic.verify.VerificationReport;
import io.jam.logic.verify.VerificationRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExecutionComponentsTest {

    private final DefaultExecutionPolicy policy =
            new DefaultExecutionPolicy("auto", 24, 2, 2, 4, 8, 8);

    @Test
    void toolTasksStaySingleTrajectory() {
        ExecutionBudget budget = policy.resolve(Intent.TOOL_TASK, "帮我查天气", 8);

        assertEquals(ExecutionTier.EASY, budget.tier());
        assertEquals(1, budget.candidates());
        assertEquals(0, budget.maxRevisions());
    }

    @Test
    void reasoningKeywordsRaiseTier() {
        ExecutionBudget budget = policy.resolve(Intent.QUESTION, "请分析并设计一个缓存方案", 8);

        assertEquals(ExecutionTier.HARD, budget.tier());
        assertEquals(8, budget.candidates());
    }

    @Test
    void longInputRaisesTier() {
        ExecutionBudget budget = policy.resolve(Intent.QUESTION, "x".repeat(220), 8);

        assertEquals(ExecutionTier.HARD, budget.tier());
    }

    @Test
    void shortInputStaysEasy() {
        ExecutionBudget budget = policy.resolve(Intent.QUESTION, "你好", 8);

        assertEquals(ExecutionTier.EASY, budget.tier());
        assertEquals(2, budget.candidates());
    }

    @Test
    void mediumInputUsesMediumCandidates() {
        ExecutionBudget budget = policy.resolve(Intent.QUESTION,
                "请介绍一下这个框架的基本情况以及它的主要用途和适用边界条件还有一些常见的使用模式和注意事项", 8);

        assertEquals(ExecutionTier.MEDIUM, budget.tier());
        assertEquals(4, budget.candidates());
    }

    @Test
    void singleModeAlwaysUsesOneCandidate() {
        DefaultExecutionPolicy single = new DefaultExecutionPolicy("single", 24, 2, 2, 4, 8, 8);

        ExecutionBudget budget = single.resolve(Intent.QUESTION, "请分析这个算法", 8);

        assertEquals(1, budget.candidates());
    }

    @Test
    void voteSelectsMajority() {
        VoteAnswerSelector selector = new VoteAnswerSelector();

        assertEquals("B", selector.select(List.of("A", "B", "B", "A", "B")));
    }

    @Test
    void voteTieKeepsEarliest() {
        VoteAnswerSelector selector = new VoteAnswerSelector();

        assertEquals("first", selector.select(List.of("first", "second")));
    }

    @Test
    void verifierRejectsBlankAndErrors() {
        DefaultVerifier verifier = new DefaultVerifier();

        assertFalse(verifier.verify(request("", false, false)).passed());
        assertFalse(verifier.verify(request("answer", true, false)).passed());
        assertFalse(verifier.verify(request("ERROR: boom", false, false)).passed());
    }

    @Test
    void verifierPassesSolidAnswer() {
        DefaultVerifier verifier = new DefaultVerifier();

        VerificationReport report = verifier.verify(request("the result is 42", false, true));

        assertTrue(report.passed());
        assertEquals("non-empty answer with tool evidence", report.reason());
    }

    private VerificationRequest request(String answer, boolean error, boolean toolUsed) {
        return new VerificationRequest("input", Intent.QUESTION, answer, toolUsed, error, 1);
    }
}
