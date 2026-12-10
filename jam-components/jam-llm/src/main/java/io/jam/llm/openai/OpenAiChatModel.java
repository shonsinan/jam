package io.jam.llm.openai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.common.url.JamURL;
import io.jam.llm.ChatModel;
import io.jam.llm.ChatRequest;
import io.jam.llm.ChatResponse;
import io.jam.llm.Message;
import io.jam.llm.ModelOptions;
import io.jam.llm.Role;
import io.jam.llm.StreamListener;
import io.jam.llm.ToolCall;
import io.jam.llm.ToolSpec;
import io.jam.llm.Usage;
import io.jam.protocol.RpcException;
import io.jam.protocol.serialize.JsonSerializer;
import io.jam.protocol.transport.Client;
import io.jam.protocol.transport.HttpTransport;
import io.jam.protocol.transport.Request;
import io.jam.protocol.transport.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI compatible chat model. Works with any provider exposing {@code /chat/completions}.
 */
public class OpenAiChatModel implements ChatModel {

    private static final String DEFAULT_BASE_URL = "https://api.openai.com/v1";

    private final ModelOptions options;
    private final String baseUrl;
    private final String apiKey;
    private final HttpTransport transport = new HttpTransport();
    private final JsonSerializer serializer = new JsonSerializer();
    private final ObjectMapper mapper = serializer.mapper();

    public OpenAiChatModel(ModelOptions options) {
        this.options = options;
        this.baseUrl = stripTrailingSlash(
                options.baseUrl() == null || options.baseUrl().isEmpty() ? DEFAULT_BASE_URL : options.baseUrl());
        String key = options.apiKey();
        if (key == null || key.isEmpty()) {
            key = System.getenv("JAM_LLM_API_KEY");
        }
        this.apiKey = key == null ? "" : key;
    }

    @Override
    public ChatResponse chat(ChatRequest request) {
        Map<String, Object> payload = buildPayload(request, false);
        String body = serializer.serialize(payload);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        if (!apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        String endpoint = baseUrl + "/chat/completions";
        try (Client client = transport.connect(JamURL.valueOf(baseUrl))) {
            Response response = client.execute(Request.post(endpoint, headers, body));
            if (!response.isSuccess()) {
                throw new RpcException("Model request failed with status " + response.status()
                        + ": " + response.body());
            }
            return parse(response.body());
        }
    }

    @Override
    public void stream(ChatRequest request, StreamListener listener) {
        Map<String, Object> payload = buildPayload(request, true);
        String body = serializer.serialize(payload);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("Accept", "text/event-stream");
        if (!apiKey.isEmpty()) {
            headers.put("Authorization", "Bearer " + apiKey);
        }
        String endpoint = baseUrl + "/chat/completions";
        try (Client client = transport.connect(JamURL.valueOf(baseUrl))) {
            client.stream(Request.post(endpoint, headers, body), new io.jam.protocol.transport.StreamListener() {
                @Override
                public void onData(String chunk) {
                    if ("[DONE]".equals(chunk)) {
                        return;
                    }
                    try {
                        JsonNode node = mapper.readTree(chunk);
                        JsonNode delta = node.path("choices").path(0).path("delta");
                        if (delta.hasNonNull("content")) {
                            listener.onToken(delta.get("content").asText());
                        }
                    } catch (Exception ignored) {
                        // ignore malformed keep-alive lines
                    }
                }

                @Override
                public void onComplete() {
                    listener.onComplete();
                }

                @Override
                public void onError(Throwable error) {
                    listener.onError(error);
                }
            });
        }
    }

    private Map<String, Object> buildPayload(ChatRequest request, boolean stream) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("model", request.getModel() == null ? options.model() : request.getModel());
        payload.put("temperature", request.getTemperature());
        payload.put("max_tokens", request.getMaxTokens());
        payload.put("messages", toMessages(request.getMessages()));
        if (!request.getTools().isEmpty()) {
            payload.put("tools", toTools(request.getTools()));
        }
        if (stream) {
            payload.put("stream", true);
        }
        return payload;
    }

    private List<Map<String, Object>> toMessages(List<Message> messages) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Message message : messages) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("role", message.role().name().toLowerCase());
            item.put("content", message.content());
            if (message.role() == Role.TOOL) {
                item.put("tool_call_id", message.toolCallId());
                if (message.toolName() != null) {
                    item.put("name", message.toolName());
                }
            }
            if (!message.toolCalls().isEmpty()) {
                List<Map<String, Object>> calls = new ArrayList<>();
                for (ToolCall call : message.toolCalls()) {
                    Map<String, Object> function = new LinkedHashMap<>();
                    function.put("name", call.name());
                    function.put("arguments", call.arguments());
                    Map<String, Object> wrapper = new LinkedHashMap<>();
                    wrapper.put("id", call.id());
                    wrapper.put("type", "function");
                    wrapper.put("function", function);
                    calls.add(wrapper);
                }
                item.put("tool_calls", calls);
            }
            result.add(item);
        }
        return result;
    }

    private List<Map<String, Object>> toTools(List<ToolSpec> tools) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (ToolSpec tool : tools) {
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", tool.name());
            function.put("description", tool.description());
            try {
                function.put("parameters", mapper.readTree(tool.parametersJson()));
            } catch (Exception e) {
                function.put("parameters", mapper.createObjectNode());
            }
            Map<String, Object> wrapper = new LinkedHashMap<>();
            wrapper.put("type", "function");
            wrapper.put("function", function);
            result.add(wrapper);
        }
        return result;
    }

    /**
     * Normalizes OpenAI usage to four fields: prompt_tokens includes cache reads, so
     * cached_tokens is subtracted into cache_read (OpenAI does not report cache creation).
     */
    static Usage parseUsage(JsonNode usageNode) {
        if (usageNode == null || usageNode.isMissingNode() || !usageNode.isObject()) {
            return Usage.empty();
        }
        int promptTotal = usageNode.path("prompt_tokens").asInt(0);
        int completion = usageNode.path("completion_tokens").asInt(0);
        // DeepSeek style: prompt_cache_hit_tokens / prompt_cache_miss_tokens
        int cacheHit = usageNode.path("prompt_cache_hit_tokens").asInt(-1);
        if (cacheHit >= 0) {
            return new Usage(Math.max(0, promptTotal - cacheHit), completion, cacheHit, 0);
        }
        // OpenAI style: prompt_tokens_details.cached_tokens
        int cached = usageNode.path("prompt_tokens_details").path("cached_tokens").asInt(0);
        return new Usage(Math.max(0, promptTotal - cached), completion, cached, 0);
    }

    ChatResponse parse(String body) {
        try {
            JsonNode root = mapper.readTree(body);
            JsonNode choice = root.path("choices").path(0);
            JsonNode message = choice.path("message");
            String content = message.hasNonNull("content") ? message.get("content").asText() : null;
            List<ToolCall> calls = new ArrayList<>();
            for (JsonNode call : message.path("tool_calls")) {
                calls.add(new ToolCall(
                        call.path("id").asText(),
                        call.path("function").path("name").asText(),
                        call.path("function").path("arguments").asText()));
            }
            String finishReason = choice.path("finish_reason").asText("stop");
            return new ChatResponse(content, calls, finishReason, parseUsage(root.path("usage")));
        } catch (Exception e) {
            throw new RpcException("Failed to parse model response", e);
        }
    }

    private String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
