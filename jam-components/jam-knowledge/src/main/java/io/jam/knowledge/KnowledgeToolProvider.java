package io.jam.knowledge;

import io.jam.knowledge.parser.ParserRegistry;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolDescription;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Exposes the knowledge base as agent tools: {@code knowledge_search} retrieves chunks
 * (with citation ids and hit-quality hints so the model can decide whether to search
 * again); {@code knowledge_ingest} imports a document from a file path on demand —
 * the user tells the agent where a file is, the agent parses and stores it.
 */
public class KnowledgeToolProvider implements ToolProvider {

    private final KnowledgeStore store;
    private final ParserRegistry parsers;

    public KnowledgeToolProvider(KnowledgeStore store) {
        this(store, new ParserRegistry());
    }

    public KnowledgeToolProvider(KnowledgeStore store, ParserRegistry parsers) {
        this.store = store;
        this.parsers = parsers;
    }

    @Override
    public String name() {
        return "knowledge";
    }

    @Override
    public List<Tool> tools() {
        return List.of(new KnowledgeSearchTool(), new KnowledgeIngestTool());
    }

    private final class KnowledgeSearchTool implements Tool {

        private static final String PARAMETERS = """
                {"type":"object","properties":{"query":{"type":"string","description":"检索关键词或问题"},"topK":{"type":"integer","description":"返回片段数，默认 3，最大 10","default":3}},"required":["query"]}
                """;

        @Override
        public ToolUi ui() {
            return ToolUi.onByDefault("知识库", "file", "检索已导入的知识库文档片段", 15);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.structured("knowledge_search",
                    new ToolDescription(
                            "在已导入的知识库文档中检索相关片段",
                            "问题需要引用已导入文档中的事实、条款或细节",
                            "检索用户长期偏好用 memory_search；尚未导入文件时先调用 knowledge_ingest",
                            "query 必填；topK 默认 3，最大 10",
                            "返回带片段编号与相关度的命中列表，编号可用于引用",
                            "query 为空或知识库不可用时返回错误"),
                    PARAMETERS, ToolPermission.READ, false);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            if (store == null) {
                return ToolResult.error("Knowledge store is not available");
            }
            Object q = call.arguments().get("query");
            String query = q == null ? "" : q.toString().trim();
            if (query.isBlank()) {
                return ToolResult.error("Missing argument: query");
            }
            int topK = intValue(call.arguments().get("topK"), 3);
            List<KnowledgeHit> hits = store.search(query, topK);
            if (hits.isEmpty()) {
                return ToolResult.ok("知识库未命中 '" + query + "'。可换关键词重试，"
                        + "或判断知识库无相关内容后基于已有信息回答。");
            }
            StringBuilder output = new StringBuilder();
            double top = hits.get(0).score();
            output.append("共 ").append(hits.size()).append(" 条命中，最高相关度 ")
                    .append(String.format("%.2f", top)).append("。");
            if (top < 0.4 || hits.size() < 2) {
                output.append("相关度偏低，建议改写关键词再检索一次；");
            }
            output.append("引用片段时请在句末标注片段编号：");
            for (KnowledgeHit hit : hits) {
                output.append("\n【").append(hit.chunkId()).append("】(")
                        .append(hit.docTitle()).append(")\n").append(hit.text());
            }
            return ToolResult.ok(output.toString());
        }

        private int intValue(Object value, int fallback) {
            if (value instanceof Number number) {
                return Math.max(1, Math.min(10, number.intValue()));
            }
            if (value != null) {
                try {
                    return Math.max(1, Math.min(10, Integer.parseInt(value.toString())));
                } catch (NumberFormatException ignored) {
                    return fallback;
                }
            }
            return fallback;
        }
    }

    /** Imports a document from a file path: parse to text, chunk, index. */
    private final class KnowledgeIngestTool implements Tool {

        private static final String PARAMETERS = """
                {"type":"object","properties":{"path":{"type":"string","description":"要导入的文件绝对路径，支持 md/txt/pdf/docx/xlsx"},"title":{"type":"string","description":"文档标题，默认取文件名","default":""},"idempotencyKey":{"type":"string","description":"可选幂等键，同一键重试不会重复导入"}},"required":["path"]}
                """;

        @Override
        public ToolUi ui() {
            return ToolUi.approvalRequired("导入文档", "file", "读取本地文件并导入知识库", 16);
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.structured("knowledge_ingest",
                    new ToolDescription(
                            "解析本地文档并导入知识库供后续检索",
                            "用户给出本地文件路径，要求读取、记住或基于该文档回答",
                            "用户只是问一般知识时不要导入；仅查已入库内容请用 knowledge_search",
                            "path 必填且必须是支持的格式；title 默认取文件名；idempotencyKey 用于安全重试",
                            "返回文档标题、切分片段数与知识库当前片段总数",
                            "文件不存在、格式不支持或解析失败时返回具体原因"),
                    PARAMETERS, ToolPermission.WRITE, true);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            if (store == null) {
                return ToolResult.error("Knowledge store is not available");
            }
            Object p = call.arguments().get("path");
            String rawPath = p == null ? "" : p.toString().trim();
            if (rawPath.isBlank()) {
                return ToolResult.error("Missing argument: path");
            }
            Path file = Path.of(rawPath);
            if (!Files.isRegularFile(file)) {
                return ToolResult.error("文件不存在: " + rawPath);
            }
            if (!parsers.supports(file)) {
                return ToolResult.error("不支持的文件格式: " + file.getFileName()
                        + "（当前支持: " + extensions() + "）");
            }
            try {
                String text = parsers.parse(file);
                Object t = call.arguments().get("title");
                String title = t == null || t.toString().isBlank()
                        ? file.getFileName().toString().replaceAll("\\.[^.]+$", "")
                        : t.toString().trim();
                int chunks = store.ingest(title, file.toAbsolutePath().toString(), text);
                return ToolResult.ok("已导入《" + title + "》：切分 " + chunks
                        + " 个片段，当前知识库共 " + store.chunkCount() + " 个片段。");
            } catch (Exception e) {
                return ToolResult.error("解析失败: " + e.getMessage());
            }
        }

        private String extensions() {
            return String.join("/", parsers.supportedExtensions().stream().sorted().toList());
        }
    }
}
