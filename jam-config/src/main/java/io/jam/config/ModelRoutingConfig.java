package io.jam.config;

/**
 * Model routing configuration, maps {@code jam.agent.default.routing.*}.
 */
public class ModelRoutingConfig {

    /** {@code fixed} always uses the agent's default model; {@code auto} scores profiles by tags. */
    public String mode = "fixed";
    /** Profile id used when auto routing has no usable candidate; empty falls back to the default. */
    public String fallback = "";
    /** Estimated token count above which {@code long-context} profiles get a bonus. */
    public int longContextThreshold = 4000;
}
