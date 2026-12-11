package io.jam.logic.intent;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LLM-backed intent classifier. Delegates to {@link RuleIntentClassifier} when no
 * {@link ChatModel} is configured, otherwise asks the model to classify the user input
 * semantically and parses the JSON response. Gracefully degrades to text extraction when
 * the model output is not valid JSON.
 */
public class LlmIntentClassifier implements IntentClassifier {

    private static final Logger LOG = LoggerFactory.getLogger(LlmIntentClassifier.class);

    private static final Pattern JSON_BLOCK = Pattern.compile("\\{.*}", Pattern.DOTALL);
    private static final Pattern INTENT_NAME = Pattern.compile("\"intent\"\\s*:\\s*\"([^\"]+)\"");

    private static final String SYSTEM_PROMPT = """
            你是一个意图分类器。请将用户的输入分类为以下意图之一：
            GREETING, QUESTION, TOOL_TASK, MEMORY_WRITE, MEMORY_QUERY, SUMMARY, CHITCHAT, UNKNOWN

            意图说明：
            - GREETING: 打招呼或问候
            - QUESTION: 提问或寻求信息
            - TOOL_TASK: 需要调用工具完成的任务（如计算、查询天气等）
            - MEMORY_WRITE: 要求记住或存储信息
            - MEMORY_QUERY: 回忆或查询之前存储的信息
            - SUMMARY: 总结或概括对话内容
            - CHITCHAT: 闲聊或日常对话
            - UNKNOWN: 无法识别的意图

            请以JSON格式输出分类结果，格式如下：
            {"intent":"TOOL_TASK","confidence":0.9,"entities":{"expression":"12*8"},"reason":"arithmetic"}

            其中：
            - intent: 意图枚举值（必须是大写）
            - confidence: 置信度（0到1之间的浮点数）
            - entities: 提取的实体（键值对，可为空对象）
            - reason: 分类理由（简短描述）

            只输出JSON，不要输出其他内容。""";

    private final ObjectMapper mapper = new ObjectMapper();
    private final RuleIntentClassifier fallback = new RuleIntentClassifier();

    private ChatModel chatModel;
    private ModelOptions modelOptions;

    /** Pulls the chat model and model options from the component map populated by the assembler. */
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
    public IntentResult classify(String input) {
        if (input == null || input.isBlank()) {
            return IntentResult.of(Intent.UNKNOWN, 1.0, "blank input");
        }
        if (chatModel == null) {
            LOG.debug("no ChatModel configured, delegating to RuleIntentClassifier");
            return fallback.classify(input);
        }
        try {
            return classifyWithLlm(input);
        } catch (Exception e) {
            LOG.warn("LLM intent classification failed, falling back to rule classifier. error={}",
                    e.toString());
            return fallback.classify(input);
        }
    }

    private IntentResult classifyWithLlm(String input) {
        ChatRequest.Builder builder = ChatRequest.builder()
                .messages(List.of(
                        Message.system(SYSTEM_PROMPT),
                        Message.user(input)))
                .temperature(0.1)
                .maxTokens(256);
        if (modelOptions != null) {
            builder.model(modelOptions.model())
                    .temperature(modelOptions.temperature())
                    .maxTokens(Math.min(modelOptions.maxTokens(), 256));
        }
        ChatResponse response = chatModel.chat(builder.build());
        String content = response == null ? null : response.content();
        if (content == null || content.isBlank()) {
            LOG.warn("LLM returned empty content, falling back to rule classifier");
            return fallback.classify(input);
        }
        return parseResponse(content.trim());
    }

    private IntentResult parseResponse(String content) {
        // Try to parse the full content as JSON first
        try {
            Map<String, Object> json = mapper.readValue(content, new TypeReference<Map<String, Object>>() {
            });
            return toIntentResult(json);
        } catch (Exception ignored) {
            // Not pure JSON — try to extract a JSON block from the text
        }
        Matcher blockMatcher = JSON_BLOCK.matcher(content);
        if (blockMatcher.find()) {
            try {
                Map<String, Object> json = mapper.readValue(blockMatcher.group(),
                        new TypeReference<Map<String, Object>>() {
                        });
                return toIntentResult(json);
            } catch (Exception ignored) {
                // JSON block also failed to parse
            }
        }
        // Last resort: try to extract just the intent name from the text
        return extractIntentFromText(content);
    }

    @SuppressWarnings("unchecked")
    private IntentResult toIntentResult(Map<String, Object> json) {
        Intent intent = parseIntent(json.get("intent"));
        double confidence = parseConfidence(json.get("confidence"));
        String reason = json.get("reason") == null ? "llm classification" : json.get("reason").toString();
        Map<String, Object> entities = parseEntities(json.get("entities"));
        return new IntentResult(intent, confidence, reason, entities);
    }

    private Intent parseIntent(Object value) {
        if (value == null) {
            return Intent.UNKNOWN;
        }
        String name = value.toString().trim().toUpperCase();
        try {
            return Intent.valueOf(name);
        } catch (IllegalArgumentException e) {
            for (Intent intent : Intent.values()) {
                if (intent.name().equalsIgnoreCase(name)) {
                    return intent;
                }
            }
            return Intent.UNKNOWN;
        }
    }

    private double parseConfidence(Object value) {
        if (value instanceof Number n) {
            return n.doubleValue();
        }
        if (value != null) {
            try {
                return Double.parseDouble(value.toString());
            } catch (NumberFormatException ignored) {
            }
        }
        return 0.5;
    }

    private Map<String, Object> parseEntities(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> entities = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                entities.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return entities;
        }
        return Collections.emptyMap();
    }

    private IntentResult extractIntentFromText(String content) {
        Matcher matcher = INTENT_NAME.matcher(content);
        if (matcher.find()) {
            Intent intent = parseIntent(matcher.group(1));
            return IntentResult.of(intent, 0.5, "llm classification (text extraction)");
        }
        String upper = content.toUpperCase();
        for (Intent intent : Intent.values()) {
            if (upper.contains(intent.name())) {
                return IntentResult.of(intent, 0.4, "llm classification (keyword match)");
            }
        }
        return IntentResult.of(Intent.UNKNOWN, 0.3, "llm classification failed to parse");
    }
}
