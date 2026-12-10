package io.jam.tool.builtin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Web search tool. By default uses Bing HTML search (accessible from mainland China without proxy
 * or API key). The endpoint is configurable so it can point at any search API.
 *
 * <p>The tool implements a quality-aware retry strategy: after the first search, results are scored
 * (title + snippet + link present, content length). If the quality is poor, the query is simplified
 * (strip quotes, remove redundant words) and retried once.
 *
 * <p>Configure with {@code -Djam.web-search.endpoint=...} or {@code JAM_WEB_SEARCH_ENDPOINT}.
 * Use {@code {query}} as the encoded query placeholder. When the endpoint returns JSON with
 * {@code AbstractText}/{@code RelatedTopics} fields (DuckDuckGo format), it is parsed as JSON;
 * otherwise the HTML is scraped for Bing-style {@code <li class="b_algo">} blocks.
 *
 * <p>Optional HTTP proxy: {@code -Djam.web-search.proxy=host:port} or
 * {@code JAM_WEB_SEARCH_PROXY=host:port}.
 */
public class WebSearchTool implements Tool {

    private static final Logger LOG = LoggerFactory.getLogger(WebSearchTool.class);

    private static final String DEFAULT_ENDPOINT =
            "https://cn.bing.com/search?q={query}&count=10&setlang=zh-CN";

    private static final String PARAMETERS = """
            {"type":"object","properties":{"query":{"type":"string","description":"search keywords"},"maxResults":{"type":"integer","description":"maximum number of results, default 5","default":5}},"required":["query"]}
            """;

    /** Matches each Bing result block: <li class="b_algo"> ... </li> */
    private static final Pattern B_ALGO_BLOCK =
            Pattern.compile("<li\\s+class=\"b_algo\"[^>]*>(.*?)(?=<li\\s+class=\"b_algo\"|<div\\s+class=\"b_ans\"|</ol>|$)",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** Within a block: <h2><a href="url">title</a></h2> */
    private static final Pattern H2_LINK =
            Pattern.compile("<h2>\\s*<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>\\s*</h2>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** Within a block: <p class="b_lineclamp2/3/4">snippet</p> */
    private static final Pattern SNIPPET =
            Pattern.compile("<p\\s+class=\"b_lineclamp[0-9]?\"[^>]*>(.*?)</p>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    /** Within a block: <cite>display-url</cite> */
    private static final Pattern CITE =
            Pattern.compile("<cite[^>]*>(.*?)</cite>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern TAG_STRIP = Pattern.compile("<[^>]+>");
    private static final Pattern ENTITY_DECODE = Pattern.compile("&[a-zA-Z]+;|&#\\d+;");

    private final String endpoint;
    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    public WebSearchTool() {
        this.endpoint = resolveEndpoint();
        this.client = buildClient();
    }

    public WebSearchTool(String endpoint) {
        this.endpoint = endpoint == null || endpoint.isBlank() ? DEFAULT_ENDPOINT : endpoint;
        this.client = buildClient();
    }

    @Override
    public ToolUi ui() {
        return ToolUi.triggered("联网搜索", "globe", "开启后，本轮对话可调用联网搜索工具", 10);
    }

    @Override
    public ToolDescriptor descriptor() {
        return ToolDescriptor.of("web_search",
                "Search the web for current information. Use it when the answer needs up-to-date "
                        + "or external facts, then cite the returned titles and links.",
                PARAMETERS);
    }

    @Override
    public ToolResult call(ToolCall call, ToolContext context) {
        Object query = call.arguments().get("query");
        if (query == null || query.toString().isBlank()) {
            return ToolResult.error("Missing argument: query");
        }
        int maxResults = parseInt(call.arguments().get("maxResults"), 5);
        String queryString = query.toString();

        try {
            List<SearchEntry> results = doSearch(queryString, maxResults);

            if (isPoorQuality(results) && !simplifyQuery(queryString).equals(queryString)) {
                String simplified = simplifyQuery(queryString);
                LOG.debug("web_search retrying with simplified query: '{}'", simplified);
                List<SearchEntry> retryResults = doSearch(simplified, maxResults);
                if (retryResults.size() > results.size()) {
                    results = retryResults;
                }
            }

            if (results.isEmpty()) {
                return ToolResult.ok("No web results found for '" + queryString + "'");
            }

            StringBuilder output = new StringBuilder("Web results for '").append(queryString).append("':\n");
            for (int i = 0; i < results.size(); i++) {
                output.append(i + 1).append(". ").append(results.get(i).format()).append('\n');
            }
            LOG.debug("web_search final result count={} query='{}'", results.size(), queryString);
            return ToolResult.ok(output.toString().trim());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return ToolResult.error("Web search interrupted");
        } catch (Exception e) {
            LOG.warn("web_search failed", e);
            return ToolResult.error("Web search failed: " + e.getMessage());
        }
    }

    // ── search + quality evaluation ──────────────────────────────────────────

    private List<SearchEntry> doSearch(String query, int maxResults) throws Exception {
        String url = buildUrl(query);
        LOG.debug("web_search query='{}' url='{}'", query, url);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                                + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                .header("Accept", "text/html,application/json;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        LOG.debug("web_search response status={} bodyLen={}", response.statusCode(),
                response.body() == null ? 0 : response.body().length());
        if (response.statusCode() / 100 != 2) {
            LOG.warn("web_search non-2xx status={} query='{}'", response.statusCode(), query);
            return List.of();
        }
        return parse(response.body(), maxResults);
    }

    /**
     * Evaluates whether results are too sparse to be useful. Poor quality means:
     * fewer than 2 results, or more than half of results have empty snippets.
     */
    private static boolean isPoorQuality(List<SearchEntry> results) {
        if (results.size() < 2) {
            return true;
        }
        int emptySnippets = 0;
        for (SearchEntry entry : results) {
            if (entry.snippet == null || entry.snippet.isBlank()) {
                emptySnippets++;
            }
        }
        return emptySnippets > results.size() / 2;
    }

    /**
     * Simplifies a query for retry: removes quotes, brackets, and trims. If the query has more
     * than 6 words, keeps only the first 4 significant words.
     */
    private static String simplifyQuery(String query) {
        String simplified = query.replaceAll("[\"''" + "\u201c\u201d" + "\\[\\]（）()【】]", " ");
        simplified = simplified.replaceAll("\\s+", " ").trim();
        String[] words = simplified.split("\\s+");
        if (words.length > 6) {
            StringBuilder sb = new StringBuilder();
            int kept = 0;
            for (String word : words) {
                if (word.length() <= 1) {
                    continue;
                }
                if (kept > 0) {
                    sb.append(' ');
                }
                sb.append(word);
                kept++;
                if (kept >= 4) {
                    break;
                }
            }
            simplified = sb.toString();
        }
        return simplified;
    }

    // ── parsing ──────────────────────────────────────────────────────────────

    private List<SearchEntry> parse(String body, int maxResults) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        String trimmed = body.stripLeading();
        if (trimmed.startsWith("{")) {
            return parseJson(body, maxResults);
        }
        return parseHtml(body, maxResults);
    }

    private List<SearchEntry> parseJson(String body, int maxResults) {
        List<SearchEntry> results = new ArrayList<>();
        try {
            JsonNode root = mapper.readTree(body);
            String abstractText = text(root, "AbstractText");
            String abstractUrl = text(root, "AbstractURL");
            if (!abstractText.isBlank()) {
                results.add(new SearchEntry(abstractText, abstractUrl, abstractText));
            }
            collectTopics(root.path("RelatedTopics"), results, maxResults);
        } catch (Exception e) {
            LOG.debug("web_search JSON parse failed, trying HTML: {}", e.getMessage());
            return parseHtml(body, maxResults);
        }
        return results.size() > maxResults ? results.subList(0, maxResults) : results;
    }

    private void collectTopics(JsonNode topics, List<SearchEntry> results, int maxResults) {
        if (!topics.isArray()) {
            return;
        }
        for (JsonNode topic : topics) {
            if (results.size() >= maxResults) {
                return;
            }
            if (topic.has("Topics")) {
                collectTopics(topic.path("Topics"), results, maxResults);
                continue;
            }
            String text = text(topic, "Text");
            String url = text(topic, "FirstURL");
            if (!text.isBlank()) {
                results.add(new SearchEntry(text, url, ""));
            }
        }
    }

    /**
     * Parses Bing HTML by splitting into {@code <li class="b_algo">} blocks, then extracting
     * title+link, snippet, and cite from each block as a unit. This avoids misalignment that
     * occurs when extracting all links and all snippets separately then zipping by index.
     */
    private List<SearchEntry> parseHtml(String body, int maxResults) {
        List<SearchEntry> results = new ArrayList<>();
        Matcher blockMatcher = B_ALGO_BLOCK.matcher(body);
        while (blockMatcher.find() && results.size() < maxResults) {
            String block = blockMatcher.group(1);

            Matcher linkMatcher = H2_LINK.matcher(block);
            if (!linkMatcher.find()) {
                continue;
            }
            String href = linkMatcher.group(1);
            String title = decode(stripTags(linkMatcher.group(2)).trim());
            if (title.isEmpty() || href.startsWith("javascript:") || href.startsWith("#")) {
                continue;
            }

            String snippet = "";
            Matcher snippetMatcher = SNIPPET.matcher(block);
            if (snippetMatcher.find()) {
                snippet = decode(stripTags(snippetMatcher.group(1)).trim());
            }

            String cite = "";
            Matcher citeMatcher = CITE.matcher(block);
            if (citeMatcher.find()) {
                cite = decode(stripTags(citeMatcher.group(1)).trim());
            }

            results.add(new SearchEntry(title, href, snippet));
        }

        if (results.isEmpty()) {
            LOG.debug("web_search HTML parse: 0 results from b_algo blocks, bodyLen={}", body.length());
        }
        return results;
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static String resolveEndpoint() {
        String configured = System.getProperty("jam.web-search.endpoint");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("JAM_WEB_SEARCH_ENDPOINT");
        }
        return configured == null || configured.isBlank() ? DEFAULT_ENDPOINT : configured;
    }

    private static HttpClient buildClient() {
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NORMAL);
        String proxy = System.getProperty("jam.web-search.proxy");
        if (proxy == null || proxy.isBlank()) {
            proxy = System.getenv("JAM_WEB_SEARCH_PROXY");
        }
        if (proxy != null && !proxy.isBlank()) {
            String[] parts = proxy.split(":", 2);
            String host = parts[0];
            int port = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 8080;
            builder.proxy(ProxySelector.of(new InetSocketAddress(host, port)));
            LOG.info("web_search using proxy {}:{}", host, port);
        }
        return builder.build();
    }

    private String buildUrl(String query) {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        if (endpoint.contains("{query}")) {
            return endpoint.replace("{query}", encoded);
        }
        return endpoint + (endpoint.contains("?") ? "&" : "?") + "q=" + encoded;
    }

    private static String stripTags(String html) {
        return TAG_STRIP.matcher(html).replaceAll("");
    }

    private static String decode(String text) {
        return ENTITY_DECODE.matcher(text).replaceAll(" ");
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isMissingNode() || value.isNull() ? "" : value.asText("");
    }

    private int parseInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return Math.max(1, number.intValue());
        }
        if (value != null) {
            try {
                return Math.max(1, Integer.parseInt(value.toString()));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    /** A single search result entry with title, url, and snippet. */
    private static final class SearchEntry {
        final String title;
        final String url;
        final String snippet;

        SearchEntry(String title, String url, String snippet) {
            this.title = title == null ? "" : title;
            this.url = url == null ? "" : url;
            this.snippet = snippet == null ? "" : snippet;
        }

        String format() {
            StringBuilder sb = new StringBuilder(title);
            if (!snippet.isBlank()) {
                sb.append("\n   ").append(snippet);
            }
            if (!url.isBlank()) {
                sb.append("\n   ").append(url);
            }
            return sb.toString();
        }
    }
}
