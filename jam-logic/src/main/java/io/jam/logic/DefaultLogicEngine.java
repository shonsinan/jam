package io.jam.logic;

import io.jam.common.extension.ExtensionLoader;
import io.jam.logic.context.ContextManager;
import io.jam.logic.context.ContextRequest;
import io.jam.logic.context.ManagedContext;
import io.jam.logic.intent.IntentClassifier;
import io.jam.logic.intent.IntentResult;
import io.jam.logic.loop.LoopController;
import io.jam.logic.loop.LoopDecision;
import io.jam.logic.loop.LoopState;
import io.jam.logic.rule.TaskContext;
import io.jam.logic.rule.TaskDecision;
import io.jam.logic.rule.TaskRuleEngine;
import io.jam.logic.score.AnswerScorer;
import io.jam.logic.score.ScoreRequest;
import io.jam.logic.score.ScoreResult;

/**
 * Default logic engine. Every sub component can be swapped through the SPI loader or via setters.
 */
public class DefaultLogicEngine implements LogicEngine {

    private IntentClassifier intentClassifier;
    private TaskRuleEngine ruleEngine;
    private ContextManager contextManager;
    private LoopController loopController;
    private AnswerScorer answerScorer;
    private double threshold = 0.5;
    private int maxContextMessages = 24;

    public DefaultLogicEngine() {
        this.intentClassifier = ExtensionLoader.getExtensionLoader(IntentClassifier.class)
                .getDefaultExtension();
        this.ruleEngine = ExtensionLoader.getExtensionLoader(TaskRuleEngine.class).getDefaultExtension();
        this.contextManager = ExtensionLoader.getExtensionLoader(ContextManager.class).getDefaultExtension();
        this.loopController = ExtensionLoader.getExtensionLoader(LoopController.class).getDefaultExtension();
        this.answerScorer = ExtensionLoader.getExtensionLoader(AnswerScorer.class).getDefaultExtension();
    }

    @Override
    public String name() {
        return "default";
    }

    @Override
    public double threshold() {
        return threshold;
    }

    public void setThreshold(double threshold) {
        this.threshold = threshold;
    }

    public void setMaxContextMessages(int maxContextMessages) {
        this.maxContextMessages = maxContextMessages;
    }

    public void setIntentClassifier(IntentClassifier intentClassifier) {
        this.intentClassifier = intentClassifier;
    }

    public void setRuleEngine(TaskRuleEngine ruleEngine) {
        this.ruleEngine = ruleEngine;
    }

    public void setContextManager(ContextManager contextManager) {
        this.contextManager = contextManager;
    }

    public void setLoopController(LoopController loopController) {
        this.loopController = loopController;
    }

    public void setAnswerScorer(AnswerScorer answerScorer) {
        this.answerScorer = answerScorer;
    }

    @Override
    public IntentResult classify(String input) {
        return intentClassifier.classify(input);
    }

    @Override
    public TaskDecision applyRules(TaskContext context) {
        return ruleEngine.evaluate(context);
    }

    @Override
    public ManagedContext manageContext(ContextRequest request) {
        if (request.maxMessages() > 0) {
            return contextManager.prepare(request);
        }
        return contextManager.prepare(new ContextRequest(request.intent(), request.systemPrompt(),
                request.memories(), request.input(), maxContextMessages, request.residentBlock()));
    }

    @Override
    public LoopDecision decide(LoopState state) {
        return loopController.decide(state);
    }

    @Override
    public ScoreResult score(ScoreRequest request) {
        return answerScorer.score(request);
    }
}
