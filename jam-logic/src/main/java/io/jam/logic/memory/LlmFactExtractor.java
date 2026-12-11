package io.jam.logic.memory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import io.jam.memory.FactKind;
import io.jam.memory.SemanticFact;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * LLM-backed fact extractor. Asks a {@link ChatModel} to scan a completed conversation
 * and return long-term semantic facts worth persisting. Returns an empty list when no
 * model is configured or the response cannot be parsed.
 */
public class LlmFactExtractor implements FactExtractor {

    private static final Logger LOG = LoggerFactory.getLogger(LlmFactExtractor.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是一个语义事实提取器。你的任务是从一段已完成的对话中提取值得长期记忆的语义事实，使智能体在跨会话中积累知识。

            事实分为三类：
            - PREFERENCE: 用户偏好（如语言、风格、格式喜好等）
            - DECISION: 已做出的决定（如选择某种方案、确认某项配置等）
            - CONSTRAINT: 约束或规则（如必须遵守的限制、不允许的行为等）

            请以JSON数组格式输出提取的事实，格式如下：
            [{"kind":"PREFERENCE","subject":"user","attribute":"language","value":"Chinese","alwaysNeeded":false}]

            其中：
            - kind: 事实类型（PREFERENCE、DECISION、CONSTRAINT，必须大写）
            - subject: 事实主体（如 user、project、session 等）
            - attribute: 属性名（如 language、format、deadline 等）
            - value: 属性值
            - alwaysNeeded: 是否每次都需要注入到上下文（true 或 false）

            只输出JSON数组，不要输出其他内容。如果没有值得记忆的事实，输出空数组 []。""";

    private ChatModel chatModel;
    private ModelOptions modelOptions;

    /** SPI no-arg constructor; call {@link #configure(Map)} before use. */
    public LlmFactExtractor() {
    }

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
    public List<SemanticFact> extract(String sessionId, String scope, String userMessage, String assistantReply) {
        if (chatModel == null) {
            return List.of();
        }
        try {
            String userPrompt = "用户输入：" + safe(userMessage) + "\n"
                    + "助手回答：" + safe(assistantReply);

            ChatRequest.Builder builder = ChatRequest.builder()
                    .messages(List.of(
                            Message.system(SYSTEM_PROMPT),
                            Message.user(userPrompt)))
                    .temperature(0.0)
                    .maxTokens(512);
            if (modelOptions != null && modelOptions.model() != null && !modelOptions.model().isBlank()) {
                builder.model(modelOptions.model());
            }
            ChatResponse response = chatModel.chat(builder.build());
            String content = response == null ? null : response.content();
            if (content == null || content.isBlank()) {
                LOG.warn("LLM fact extraction returned empty content");
                return List.of();
            }
            return parseFacts(content, scope);
        } catch (Exception e) {
            LOG.warn("LLM fact extraction failed, returning empty list. error={}", e.toString());
            return List.of();
        }
    }

    private List<SemanticFact> parseFacts(String content, String scope) {
        try {
            JsonNode root = MAPPER.readTree(stripCodeFences(content));
            if (!root.isArray()) {
                LOG.warn("LLM fact extraction response is not a JSON array");
                return List.of();
            }
            List<SemanticFact> facts = new ArrayList<>();
            for (JsonNode node : root) {
                FactKind kind = parseKind(node.path("kind").asText("PREFERENCE"));
                String subject = node.path("subject").asText("");
                String attribute = node.path("attribute").asText("");
                String value = node.path("value").asText("");
                boolean alwaysNeeded = node.path("alwaysNeeded").asBoolean(false);
                if (attribute.isBlank() || value.isBlank()) {
                    continue;
                }
                facts.add(SemanticFact.of(scope, kind, subject, attribute, value, alwaysNeeded));
            }
            return facts;
        } catch (Exception e) {
            LOG.warn("Failed to parse fact extraction response. error={}", e.toString());
            return List.of();
        }
    }

    private static FactKind parseKind(String value) {
        if (value == null || value.isBlank()) {
            return FactKind.PREFERENCE;
        }
        try {
            return FactKind.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return FactKind.PREFERENCE;
        }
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
}
