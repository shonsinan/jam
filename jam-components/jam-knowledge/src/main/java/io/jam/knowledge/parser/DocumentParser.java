package io.jam.knowledge.parser;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Document parser extension point: converts a file into plain text for ingestion.
 * Implementations are registered in {@link ParserRegistry} by supported extension;
 * heavy formats (pdf/docx/xlsx) are optional and only registered when their libraries
 * are present on the classpath.
 */
public interface DocumentParser {

    /** Lowercase extension this parser handles, without the dot (e.g. "pdf"). */
    String extension();

    /** Extracts plain text from the file. */
    String extract(Path file) throws IOException;
}
