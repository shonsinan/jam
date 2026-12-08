package io.jam.logic.score;

import java.util.ArrayList;
import java.util.List;

/**
 * Heuristic scorer: non empty answers, tool evidence and lexical overlap raise the score, errors
 * and empty answers lower it.
 */
public class DefaultAnswerScorer implements AnswerScorer {

    @Override
    public ScoreResult score(ScoreRequest request) {
        double score = 0.35;
        List<String> signals = new ArrayList<>();
        String answer = request.answer();
        if (answer != null && !answer.isBlank()) {
            score += 0.35;
            signals.add("non-empty");
        }
        if (request.toolUsed()) {
            score += 0.10;
            signals.add("tool-evidence");
        }
        if (answer != null && request.input() != null) {
            int overlap = 0;
            String lowerAnswer = answer.toLowerCase();
            for (String token : request.input().toLowerCase().split("[^\\p{L}\\p{N}]+")) {
                if (token.length() >= 2 && lowerAnswer.contains(token)) {
                    overlap++;
                }
            }
            if (overlap > 0) {
                score += Math.min(0.2, overlap * 0.05);
                signals.add("overlap=" + overlap);
            }
        }
        if (request.error()) {
            score -= 0.4;
            signals.add("error");
        }
        score = Math.max(0.0, Math.min(1.0, score));
        return new ScoreResult(score, signals.isEmpty() ? "no signals" : String.join(",", signals), signals);
    }
}
