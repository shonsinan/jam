package io.jam.memory;

import java.util.ArrayList;
import java.util.List;

/**
 * Chinese bigram tokenizer: splits text into adjacent character pairs (chapter 13).
 * CJK text has no natural word boundaries, so bigrams serve as the indexing unit.
 */
public final class BigramTokenizer {

    private BigramTokenizer() {
    }

    public static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        if (text == null || text.length() < 2) {
            return tokens;
        }
        String normalized = text.trim().toLowerCase();
        for (int i = 0; i < normalized.length() - 1; i++) {
            tokens.add(normalized.substring(i, i + 2));
        }
        return tokens;
    }
}
