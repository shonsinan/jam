package io.jam.ui.html;

import io.jam.ui.UiAudit;
import io.jam.ui.UiCapability;
import io.jam.ui.UiChatResult;
import io.jam.ui.UiComponentInfo;
import io.jam.ui.UiContext;
import io.jam.ui.UiFeature;
import io.jam.ui.UiOptions;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlUiProviderTest {

    @Test
    void servesStateChatAndIndex() throws Exception {
        HtmlUiProvider provider = new HtmlUiProvider();
        provider.start(new StubContext(), new UiOptions("127.0.0.1", 0));
        try {
            HttpClient client = HttpClient.newHttpClient();
            String base = "http://127.0.0.1:" + provider.port();

            HttpResponse<String> state = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/state")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, state.statusCode());
            assertTrue(state.body().contains("demo-app"));
            assertTrue(state.body().contains("llm.chat-model"));
            assertTrue(state.body().contains("web-search"));
            assertTrue(state.body().contains("联网搜索"));

            HttpResponse<String> chat = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/chat"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "{\"sessionId\":\"s1\",\"input\":\"hello\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, chat.statusCode());
            assertTrue(chat.body().contains("echo: hello"));

            HttpResponse<String> activated = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/chat"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(
                                    "{\"sessionId\":\"s1\",\"input\":\"hello\",\"features\":[\"web-search\"]}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, activated.statusCode());
            assertTrue(activated.body().contains("features=[web-search]"));

            HttpResponse<String> imported = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/api/knowledge/import"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{\"path\":\"D:\\\\manual.pdf\"}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, imported.statusCode());
            assertTrue(imported.body().contains("D:\\\\manual.pdf"));
            assertTrue(imported.body().contains("\"chunks\":3"));

            HttpResponse<String> index = client.send(
                    HttpRequest.newBuilder(URI.create(base + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, index.statusCode());
            assertTrue(index.body().toLowerCase().contains("<html"));
        } finally {
            provider.stop();
        }
    }

    private static final class StubContext implements UiContext {

        @Override
        public String applicationName() {
            return "demo-app";
        }

        @Override
        public List<UiComponentInfo> components() {
            return List.of(new UiComponentInfo("llm.chat-model", "Chat Model", "llm", "ChatModel",
                    "io.jam.llm.MockChatModel", true, "active", List.of("chat")));
        }

        @Override
        public List<UiCapability> capabilities() {
            return List.of();
        }

        @Override
        public List<UiFeature> features() {
            return List.of(new UiFeature("web-search", "联网搜索", "globe", "开启后本轮可用",
                    "composer", List.of("web_search"), false, true, 10));
        }

        @Override
        public UiChatResult chat(String sessionId, String input) {
            return new UiChatResult(sessionId, "echo: " + input, 1, "stop");
        }

        @Override
        public UiChatResult chat(String sessionId, String input, List<String> activeFeatures) {
            return new UiChatResult(sessionId, "echo: " + input + " features=" + activeFeatures, 1, "stop");
        }

        @Override
        public Object invokeAction(String capabilityId, String action, Map<String, Object> arguments) {
            return "ok";
        }

        @Override
        public String importKnowledgeDocument(String path) {
            return "已导入 " + path;
        }

        @Override
        public int knowledgeChunkCount() {
            return 3;
        }

        @Override
        public List<String> knowledgeSupportedExtensions() {
            return List.of("md", "pdf");
        }

        @Override
        public List<UiAudit> recentAudit(int limit) {
            return List.of();
        }
    }
}
