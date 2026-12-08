package io.jam.logic.intent;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic, rule based intent classifier. Fast, dependency free and good enough to route the
 * agent loop; an LLM based classifier can replace it through the same SPI.
 */
public class RuleIntentClassifier implements IntentClassifier {

    private static final Pattern EXPRESSION = Pattern.compile("[0-9][0-9+\\-*/().\\s]*");
    private static final Pattern CITY = Pattern.compile("([\\u4e00-\\u9fa5]{2,8})天气");

    @Override
    public IntentResult classify(String input) {
        if (input == null || input.isBlank()) {
            return IntentResult.of(Intent.UNKNOWN, 1.0, "blank input");
        }
        String text = input.trim();
        String lower = text.toLowerCase();

        Map<String, Object> entities = new LinkedHashMap<>();
        Matcher expression = EXPRESSION.matcher(text);
        String best = null;
        while (expression.find()) {
            String candidate = expression.group().trim();
            if ((best == null || candidate.length() > best.length())
                    && candidate.matches(".*[+\\-*/].*")) {
                best = candidate;
            }
        }
        if (best != null) {
            entities.put("expression", best);
            return new IntentResult(Intent.TOOL_TASK, 0.9, "arithmetic expression", entities);
        }
        if (lower.contains("天气") || lower.contains("weather")) {
            Matcher city = CITY.matcher(text);
            entities.put("city", city.find() ? city.group(1) : "北京");
            return new IntentResult(Intent.TOOL_TASK, 0.85, "weather query", entities);
        }
        if (lower.startsWith("记住") || lower.startsWith("请记住") || lower.startsWith("remember")) {
            return IntentResult.of(Intent.MEMORY_WRITE, 0.85, "remember request");
        }
        if (lower.contains("回忆") || lower.contains("之前说") || lower.contains("记忆")
                || lower.contains("remembered") || lower.contains("memory")) {
            return IntentResult.of(Intent.MEMORY_QUERY, 0.75, "memory recall");
        }
        if (lower.contains("总结") || lower.contains("汇总") || lower.contains("概括")
                || lower.contains("summary") || lower.contains("summarize")) {
            return IntentResult.of(Intent.SUMMARY, 0.8, "summary request");
        }
        if (text.contains("?") || text.contains("？") || lower.contains("how")
                || lower.contains("why") || lower.contains("what") || text.contains("如何")
                || text.contains("怎么") || text.contains("为什么") || text.contains("是什么")
                || text.endsWith("吗")) {
            return IntentResult.of(Intent.QUESTION, 0.7, "question");
        }
        if (lower.startsWith("你好") || lower.startsWith("您好") || lower.startsWith("hello")
                || lower.startsWith("hi")) {
            return IntentResult.of(Intent.GREETING, 0.8, "greeting");
        }
        return IntentResult.of(Intent.CHITCHAT, 0.5, "default conversation");
    }
}
