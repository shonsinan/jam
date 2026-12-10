package io.jam.knowledge.parser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Routes files to parsers by extension. Plain text formats are always available;
 * pdf/docx/xlsx parsers self-register only when their libraries are on the classpath
 * (optional dependencies), so the module stays usable without them.
 */
public class ParserRegistry {

    private static final Logger LOG = LoggerFactory.getLogger(ParserRegistry.class);

    private final Map<String, DocumentParser> parsers = new ConcurrentHashMap<>();

    public ParserRegistry() {
        register(new PlainTextParser("md"));
        register(new PlainTextParser("txt"));
        register(new PlainTextParser("log"));
        register(new PlainTextParser("json"));
        registerIfPresent("org.apache.pdfbox.pdmodel.PDDocument", "pdf");
        registerIfPresent("org.apache.poi.xwpf.usermodel.XWPFDocument", "office");
    }

    public void register(DocumentParser parser) {
        parsers.put(parser.extension(), parser);
    }

    public boolean supports(Path file) {
        return parserFor(file).isPresent();
    }

    public Optional<DocumentParser> parserFor(Path file) {
        String name = file.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return Optional.empty();
        }
        return Optional.ofNullable(parsers.get(name.substring(dot + 1).toLowerCase()));
    }

    /** Parses the file to plain text. Throws when the format is unsupported. */
    public String parse(Path file) throws IOException {
        DocumentParser parser = parserFor(file)
                .orElseThrow(() -> new IOException("不支持的文件格式: " + file.getFileName()));
        return parser.extract(file);
    }

    /** Extensions with an available parser (for UI display / capability listing). */
    public java.util.Set<String> supportedExtensions() {
        return java.util.Collections.unmodifiableSet(parsers.keySet());
    }

    private void registerIfPresent(String probeClass, String parserName) {
        try {
            Class.forName(probeClass);
            DocumentParser parser = switch (parserName) {
                case "pdf" -> new PdfParser();
                case "office" -> new OfficeParser();
                default -> null;
            };
            if (parser != null) {
                register(parser);
                if ("office".equals(parserName)) {
                    parsers.put("xlsx", parser);
                }
                LOG.info("knowledge parser registered: {}", parserName);
            }
        } catch (ClassNotFoundException e) {
            LOG.info("knowledge parser '{}' not registered (library not on classpath)", parserName);
        }
    }

    /** Plain text formats: content is read as-is. */
    private static final class PlainTextParser implements DocumentParser {
        private final String extension;

        private PlainTextParser(String extension) {
            this.extension = extension;
        }

        @Override
        public String extension() {
            return extension;
        }

        @Override
        public String extract(Path file) throws IOException {
            return Files.readString(file, StandardCharsets.UTF_8);
        }
    }
}
