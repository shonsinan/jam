package io.jam.tool.builtin;

import com.sun.net.httpserver.HttpServer;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebSearchToolTest {

    private HttpServer server;
    private WebSearchTool tool;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/search", exchange -> {
            byte[] body = """
                    {"AbstractText":"Java is a programming language",
                     "AbstractURL":"https://example.com/java",
                     "RelatedTopics":[{"Text":"Java platform","FirstURL":"https://example.com/platform"},
                     {"Topics":[{"Text":"Nested topic","FirstURL":"https://example.com/nested"}]}]}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        tool = new WebSearchTool("http://127.0.0.1:" + server.getAddress().getPort() + "/search?q={query}");
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void declaresTriggeredUiFeature() {
        assertEquals("联网搜索", tool.ui().label());
        assertEquals("globe", tool.ui().icon());
        assertTrue(tool.ui().requiresActivation());
        assertFalse(tool.ui().defaultActive());
    }

    @Test
    void returnsAbstractAndNestedTopics() {
        ToolResult result = tool.call(
                new ToolCall("web_search", Map.of("query", "java", "maxResults", 5)),
                ToolContext.of("s1"));

        assertTrue(result.success(), () -> "unexpected error: " + result.error());
        assertTrue(result.content().contains("Java is a programming language"));
        assertTrue(result.content().contains("https://example.com/java"));
        assertTrue(result.content().contains("Nested topic"));
        assertTrue(result.content().contains("https://example.com/nested"));
    }

    @Test
    void respectsMaxResults() {
        ToolResult result = tool.call(
                new ToolCall("web_search", Map.of("query", "java", "maxResults", 1)),
                ToolContext.of("s1"));

        assertTrue(result.success());
        assertTrue(result.content().contains("Java is a programming language"));
        assertFalse(result.content().contains("Java platform"));
    }

    @Test
    void rejectsMissingQuery() {
        ToolResult result = tool.call(new ToolCall("web_search", Map.of()), ToolContext.of("s1"));

        assertFalse(result.success());
        assertTrue(result.error().contains("query"));
    }

    @Test
    void parsesBingHtmlResults() throws Exception {
        HttpServer htmlServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        htmlServer.createContext("/bing", exchange -> {
            String html = """
                    <html><body>
                    <li class="b_algo">
                      <h2><a href="https://example.com/java-tutorial">Java Tutorial</a></h2>
                      <div class="b_caption"><p class="b_lineclamp2">Learn Java programming from basics to advanced.</p></div>
                    </li>
                    <li class="b_algo">
                      <h2><a href="https://example.com/spring">Spring Framework Guide</a></h2>
                      <div class="b_caption"><p class="b_lineclamp4">Comprehensive guide to the Spring framework.</p></div>
                    </li>
                    </body></html>
                    """;
            byte[] body = html.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        htmlServer.start();
        WebSearchTool bingTool = new WebSearchTool(
                "http://127.0.0.1:" + htmlServer.getAddress().getPort() + "/bing?q={query}");
        try {
            ToolResult result = bingTool.call(
                    new ToolCall("web_search", Map.of("query", "java tutorial", "maxResults", 5)),
                    ToolContext.of("s1"));

            assertTrue(result.success(), () -> "unexpected error: " + result.error());
            assertTrue(result.content().contains("Java Tutorial"));
            assertTrue(result.content().contains("https://example.com/java-tutorial"));
            assertTrue(result.content().contains("Learn Java programming"));
            assertTrue(result.content().contains("Spring Framework Guide"));
            assertTrue(result.content().contains("https://example.com/spring"));
        } finally {
            htmlServer.stop(0);
        }
    }
}
