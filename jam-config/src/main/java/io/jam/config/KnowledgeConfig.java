package io.jam.config;

/**
 * Knowledge base configuration: pre-ingested document corpus searchable via the
 * knowledge_search tool. Disabled by default.
 */
public class KnowledgeConfig {

    /** Master switch. */
    public boolean enabled = false;
    /** Directory scanned at startup; files with a registered parser are ingested. */
    public String dir = "";
    /** SQLite database path; defaults to the system temp dir. */
    public String dbPath = "";
}
