package io.jam.logic.score;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LLM-powered answer scorer: delegates evaluation to a {@link ChatModel} that judges the answer
 * on relevance, accuracy, hallucination and completeness. Falls back to {@link DefaultAnswerScorer}
 * when no model is configured, and degrades gracefully on malformed responses.
 */
public class LlmAnswerScorer implements AnswerScorer {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final Pattern SCORE_PATTERN =
            Pattern.compile("\"score\"\\s*:\\s*([0-9]*\\.?[0-9]+)");

    private static final String SYSTEM_PROMPT =
            "你是答案质量评估器。从四个维度评估回答：是否回答了问题、答案是否准确、" +
            "是否存在幻觉、答案是否完整。分数0到1。" +
            "只输出JSON：{\"score\":0.8,\"reason\":\"说明\",\"signals\":[\"relevant\"]}";

    private final DefaultAnswerScorer fallback = new DefaultAnswerScorer();
    private ChatModel chatModel;
    private ModelOptions modelOptions;

    /** SPI no-arg constructor; call {@link #configure(Map)} before use. */
    public LlmAnswerScorer() {
    }

    public void configure(Map<String, Object> components) {
        Object model = components.get("chatModel");
        if (model instanceof ChatModel cm) {
            this.chatModel = cm;
        }
        Object options = components.get("modelOptions");
        if (options instanceof ModelOptions mo) {
            this.modelOptions = mo;
        }
    }

    @Override
    public ScoreResult score(ScoreRequest request) {
        if (chatModel == null) {
            return fallback.score(request);
        }
        try {
            String userPrompt = "用户输入：" + safe(request.input()) + "\n"
                    + "意图：" + (request.intent() == null ? "UNKNOWN" : request.intent()) + "\n"
                    + "回答：" + safe(request.answer()) + "\n"
                    + "使用工具：" + request.toolUsed() + "\n"
                    + "出错：" + request.error() + "\n"
                    + "步骤：" + request.step();

            ChatRequest.Builder builder = ChatRequest.builder()
                    .messages(List.of(
                            Message.system(SYSTEM_PROMPT),
                            Message.user(userPrompt)))
                    .temperature(0.0)
                    .maxTokens(resolveMaxTokens());
            if (modelOptions != null && modelOptions.model() != null && !modelOptions.model().isEmpty()) {
                builder.model(modelOptions.model());
            }
            ChatResponse response = chatModel.chat(builder.build());
            String content = response.content();
            if (content == null || content.isBlank()) {
                return fallback.score(request);
            }
            return parseResponse(content);
        } catch (Exception e) {
            return fallback.score(request);
        }
    }

    private int resolveMaxTokens() {
        int max = modelOptions == null ? 2048 : modelOptions.maxTokens();
        return Math.min(max, 256);
    }

    private ScoreResult parseResponse(String content) {
        try {
            JsonNode root = MAPPER.readTree(stripCodeFences(content));
            double score = clamp(root.path("score").asDouble(0.5));
            String reason = root.path("reason").asText("llm-evaluated");
            List<String> signals = new ArrayList<>();
            JsonNode signalsNode = root.path("signals");
            if (signalsNode.isArray()) {
                for (JsonNode s : signalsNode) {
                    signals.add(s.asText());
                }
            }
            if (signals.isEmpty()) {
                signals.add("llm-evaluated");
            }
            return new ScoreResult(score, reason, signals);
        } catch (Exception e) {
            return extractFallback(content);
        }
    }

    private ScoreResult extractFallback(String content) {
        double score = 0.5;
        Matcher matcher = SCORE_PATTERN.matcher(content);
        if (matcher.find()) {
            try {
                score = clamp(Double.parseDouble(matcher.group(1)));
            } catch (NumberFormatException ignored) {
            }
        }
        return new ScoreResult(score, "llm-parse-fallback", List.of("llm-parse-fallback"));
    }

    private static String stripCodeFences(String content) {
        String trimmed = content.trim();
        if (trimmed.startsWith("```")) {
            int newline = trimmed.indexOf('\n');
            if (newline >= 0) {
                trimmed = trimmed.substring(newline + 1);
            }
            int fence = trimmed.lastIndexOf("```");
            if (fence >= 0) {
                trimmed = trimmed.substring(0, fence);
            }
        }
        return trimmed.trim();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static double clamp(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }
}
