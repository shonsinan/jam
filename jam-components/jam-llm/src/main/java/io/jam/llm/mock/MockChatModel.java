package io.jam.llm.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import io.jam.llm.Role;
import io.jam.llm.ToolCall;
import io.jam.llm.ToolSpec;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Deterministic model used for offline demos and tests. Emits tool calls for simple arithmetic and
 * weather questions, otherwise echoes the request.
 */
public class MockChatModel implements ChatModel {

    private static final Pattern EXPRESSION = Pattern.compile("[0-9][0-9+\\-*/().\\s]*");
    private static final Pattern CITY = Pattern.compile("([\\u4e00-\\u9fa5]{2,8})天气");

    private final ModelOptions options;
    private final ObjectMapper mapper = new ObjectMapper();
    private final AtomicInteger sequence = new AtomicInteger();

    public MockChatModel(ModelOptions options) {
        this.options = options;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        List<Message> messages = request.getMessages();
        if (messages.isEmpty()) {
            return ChatResponse.text("Mock 模型已就绪");
        }
        Message last = messages.get(messages.size() - 1);
        if (last.role() == Role.TOOL) {
            return ChatResponse.text("工具[" + last.toolName() + "]返回：" + last.content());
        }
        String input = last.content() == null ? "" : last.content();
        Set<String> tools = request.getTools().stream()
                .map(ToolSpec::name)
                .collect(Collectors.toSet());

        String expression = extractExpression(input);
        if (expression != null && tools.contains("calculator")) {
            return ChatResponse.toolCalls(List.of(new ToolCall(
                    "call-" + sequence.incrementAndGet(),
                    "calculator",
                    toJson(Map.of("expression", expression)))));
        }
        if (input.contains("天气") && tools.contains("weather")) {
            return ChatResponse.toolCalls(List.of(new ToolCall(
                    "call-" + sequence.incrementAndGet(),
                    "weather",
                    toJson(Map.of("city", extractCity(input))))));
        }
        String lower = input.toLowerCase();
        if ((input.contains("搜索") || input.contains("搜一下") || input.contains("最新")
                || lower.contains("search")) && tools.contains("web_search")) {
            return ChatResponse.toolCalls(List.of(new ToolCall(
                    "call-" + sequence.incrementAndGet(),
                    "web_search",
                    toJson(Map.of("query", input, "maxResults", 5)))));
        }
        if (input.contains("记住") && tools.contains("memory_write")) {
            String body = input.replaceFirst("^.*?记住[：:]?", "").trim();
            String value = body.isEmpty() ? input : body;
            return ChatResponse.toolCalls(List.of(new ToolCall(
                    "call-" + sequence.incrementAndGet(),
                    "memory_write",
                    toJson(Map.of("subject", "用户", "attribute", "备注", "value", value)))));
        }
        if ((input.contains("回忆") || input.contains("还记得") || input.contains("查阅记忆"))
                && tools.contains("memory_search")) {
            String query = input.replaceFirst("^(回忆|还记得|查阅记忆)[：:]?", "").trim();
            if (query.isEmpty()) {
                query = input;
            }
            // Also try stripping common leading particles so the query matches fact fields better
            query = query.replaceFirst("^(我的|你的|他的|她的)", "").trim();
            if (query.isEmpty()) {
                query = input;
            }
            return ChatResponse.toolCalls(List.of(new ToolCall(
                    "call-" + sequence.incrementAndGet(),
                    "memory_search",
                    toJson(Map.of("query", query, "limit", 5)))));
        }
        if ((input.startsWith("!") || input.contains("执行命令")) && tools.contains("shell")) {
            String command = input.startsWith("!")
                    ? input.substring(1).trim()
                    : input.replaceFirst("^.*?执行命令[：:]?", "").trim();
            if (!command.isEmpty()) {
                return ChatResponse.toolCalls(List.of(new ToolCall(
                        "call-" + sequence.incrementAndGet(),
                        "shell",
                        toJson(Map.of("command", command)))));
            }
        }
        return ChatResponse.text("Mock 模型回复：" + input);
    }

    private String extractExpression(String input) {
        Matcher matcher = EXPRESSION.matcher(input);
        String best = null;
        while (matcher.find()) {
            String candidate = matcher.group().trim();
            if (best == null || candidate.length() > best.length()) {
                best = candidate;
            }
        }
        if (best != null && best.matches(".*[+\\-*/].*")) {
            return best;
        }
        return null;
    }

    private String extractCity(String input) {
        Matcher matcher = CITY.matcher(input);
        return matcher.find() ? matcher.group(1) : "北京";
    }

    private String toJson(Map<String, Object> value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }
}
