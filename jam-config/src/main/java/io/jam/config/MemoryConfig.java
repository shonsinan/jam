package io.jam.config;

/**
 * Layered memory configuration, maps {@code jam.memory.*}.
 */
public class MemoryConfig {

    public boolean enabled = true;
    /** SPI name of the MemoryStore implementation: {@code in-memory} (default) or {@code persistent}. */
    public String store = "in-memory";
    /** Scope used for semantic facts and episodes. */
    public String scope = "default";
    /** Token budget of the resident block rendered into every request. */
    public int residentBudget = 600;
    /** Number of recent session records loaded into the context window. */
    public int window = 20;
}
