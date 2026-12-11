package io.jam.logic.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Two-phase verifier: rule-based checks first, then an LLM consistency check when
 * tool results are involved. Replaces the surface-marker-only {@link DefaultVerifier}
 * with deeper fact-consistency analysis.
 */
public class FactConsistencyVerifier implements Verifier {

    private static final Logger LOG = LoggerFactory.getLogger(FactConsistencyVerifier.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SYSTEM_PROMPT = """
            你是一个事实一致性检查器。你的任务是验证回答是否与工具返回的事实一致。请检查以下三个方面：
            1. 答案是否与工具返回的事实一致
            2. 答案是否包含工具结果中没有的信息（幻觉检测）
            3. 答案是否完整回答了用户的问题

            请以JSON格式输出结果，格式如下：
            {"passed": true, "reason": "answer is consistent with tool results", "evidence": ["no hallucination detected"]}
            {"passed": false, "reason": "answer contains information not present in tool results", "evidence": ["hallucination: ..."]}

            只输出JSON，不要输出其他内容。""";

    private ChatModel chatModel;
    private ModelOptions modelOptions;

    /** SPI no-arg constructor; call {@link #configure(Map)} before use. */
    public FactConsistencyVerifier() {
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
    public VerificationReport verify(VerificationRequest request) {
        String answer = request.answer();

        // Phase 1: rule-based checks (always run, same as DefaultVerifier)
        if (answer == null || answer.isBlank()) {
            return VerificationReport.fail("answer is empty", "empty");
        }
        if (request.error()) {
            return VerificationReport.fail("a tool or previous step failed", "tool-error");
        }
        if (answer.contains("ERROR:")) {
            return VerificationReport.fail("answer contains an error marker", "error-marker");
        }

        VerificationReport ruleResult = VerificationReport.pass(request.toolUsed()
                ? "non-empty answer with tool evidence" : "non-empty answer");

        // Phase 2: LLM-based consistency check
        if (chatModel == null || !request.toolUsed()) {
            return ruleResult;
        }

        return llmConsistencyCheck(request, answer, ruleResult);
    }

    private VerificationReport llmConsistencyCheck(VerificationRequest request, String answer,
                                                    VerificationReport fallback) {
        String userMessage = "用户问题：" + request.input() + "\n\n待验证回答：" + answer;

        ChatRequest.Builder builder = ChatRequest.builder()
                .messages(List.of(
                        Message.system(SYSTEM_PROMPT),
                        Message.user(userMessage)))
                .temperature(0.0);
        if (modelOptions != null) {
            if (modelOptions.model() != null && !modelOptions.model().isBlank()) {
                builder.model(modelOptions.model());
            }
            builder.maxTokens(modelOptions.maxTokens());
        }

        try {
            ChatResponse response = chatModel.chat(builder.build());
            String content = response.content();
            if (content == null || content.isBlank()) {
                return fallback;
            }
            return parseConsistencyResponse(content, fallback);
        } catch (Exception e) {
            LOG.warn("LLM consistency check failed, falling back to rule result. error={}", e.toString());
            return fallback;
        }
    }

    private VerificationReport parseConsistencyResponse(String content, VerificationReport fallback) {
        try {
            JsonNode root = MAPPER.readTree(content);
            boolean passed = root.path("passed").asBoolean(true);
            String reason = root.path("reason").asText("");
            JsonNode evidenceNode = root.path("evidence");
            List<String> evidence = new ArrayList<>();
            if (evidenceNode.isArray()) {
                for (JsonNode item : evidenceNode) {
                    evidence.add(item.asText());
                }
            }
            if (passed) {
                return VerificationReport.pass(reason.isEmpty()
                        ? "LLM consistency check passed" : reason);
            }
            return VerificationReport.fail(reason.isEmpty()
                    ? "LLM consistency check failed" : reason, evidence.toArray(new String[0]));
        } catch (Exception e) {
            LOG.debug("JSON parsing failed, defaulting to pass. content={} error={}", content, e.toString());
            return fallback;
        }
    }
}
