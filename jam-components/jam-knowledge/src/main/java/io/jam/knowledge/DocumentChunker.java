package io.jam.knowledge;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits documents into retrieval chunks. Paragraphs (blank-line separated) are aggregated
 * into windows of about {@code maxChars}; a paragraph longer than the window is hard-split
 * with a small overlap so sentences are not torn apart.
 */
public final class DocumentChunker {

    private final int maxChars;
    private final int overlapChars;

    public DocumentChunker() {
        this(500, 60);
    }

    public DocumentChunker(int maxChars, int overlapChars) {
        this.maxChars = Math.max(100, maxChars);
        this.overlapChars = Math.max(0, Math.min(overlapChars, this.maxChars / 4));
    }

    public List<String> split(String text) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return chunks;
        }
        String[] paragraphs = text.split("\\n\\s*\\n");
        StringBuilder current = new StringBuilder();
        for (String raw : paragraphs) {
            String paragraph = raw.trim();
            if (paragraph.isEmpty()) {
                continue;
            }
            if (paragraph.length() > maxChars) {
                flush(chunks, current);
                splitLongParagraph(paragraph, chunks);
                continue;
            }
            if (current.length() + paragraph.length() + 1 > maxChars) {
                flush(chunks, current);
            }
            if (current.length() > 0) {
                current.append('\n');
            }
            current.append(paragraph);
        }
        flush(chunks, current);
        return chunks;
    }

    private void splitLongParagraph(String paragraph, List<String> chunks) {
        int step = maxChars - overlapChars;
        for (int start = 0; start < paragraph.length(); start += step) {
            chunks.add(paragraph.substring(start, Math.min(paragraph.length(), start + maxChars)));
        }
    }

    private void flush(List<String> chunks, StringBuilder current) {
        if (current.length() > 0) {
            chunks.add(current.toString());
            current.setLength(0);
        }
    }
}
