package io.jam.config;

import io.jam.common.util.StringUtils;

/**
 * Validates required configuration entries before the kernel starts.
 */
public final class ConfigValidator {

    private ConfigValidator() {
    }

    public static void validate(JamConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("JamConfig must not be null");
        }
        AgentDefinitionConfig agent = config.agent.defaultAgent;
        if (agent == null) {
            throw new IllegalArgumentException("jam.agent.default must be configured");
        }
        if (StringUtils.isBlank(agent.name)) {
            throw new IllegalArgumentException("jam.agent.default.name must not be blank");
        }
        if (agent.model == null) {
            throw new IllegalArgumentException("jam.agent.default.model must be configured");
        }
        if (StringUtils.isBlank(agent.model.provider)) {
            throw new IllegalArgumentException("jam.agent.default.model.provider must not be blank");
        }
        String mode = agent.routing == null ? "fixed" : agent.routing.mode;
        if (!"fixed".equalsIgnoreCase(mode) && !"auto".equalsIgnoreCase(mode)) {
            throw new IllegalArgumentException(
                    "jam.agent.default.routing.mode must be 'fixed' or 'auto'");
        }
        if (agent.models != null) {
            for (ModelConfig model : agent.models) {
                if (model == null || StringUtils.isBlank(model.provider)) {
                    throw new IllegalArgumentException(
                            "jam.agent.default.models[].provider must not be blank");
                }
            }
        }
        if (agent.maxSteps <= 0) {
            throw new IllegalArgumentException("jam.agent.default.max-steps must be positive");
        }
        String permission = StringUtils.isBlank(agent.toolPermission)
                ? "read" : agent.toolPermission.trim().toLowerCase(java.util.Locale.ROOT);
        if (!permission.equals("read") && !permission.equals("write")
                && !permission.equals("irreversible")) {
            throw new IllegalArgumentException(
                    "jam.agent.default.tool-permission must be 'read', 'write' or 'irreversible'");
        }
        if (config.memory != null && config.memory.residentBudget <= 0) {
            throw new IllegalArgumentException("jam.memory.resident-budget must be positive");
        }
        if (config.skills != null) {
            String skillsMode = StringUtils.isBlank(config.skills.mode)
                    ? "lenient" : config.skills.mode.trim().toLowerCase(java.util.Locale.ROOT);
            if (!skillsMode.equals("strict") && !skillsMode.equals("lenient")) {
                throw new IllegalArgumentException(
                        "jam.skills.mode must be 'strict' or 'lenient'");
            }
        }
        if (config.logic != null && config.logic.execution != null) {
            ExecutionConfig execution = config.logic.execution;
            if (!"single".equalsIgnoreCase(execution.mode) && !"auto".equalsIgnoreCase(execution.mode)) {
                throw new IllegalArgumentException(
                        "jam.logic.execution.mode must be 'single' or 'auto'");
            }
            if (execution.maxActions <= 0) {
                throw new IllegalArgumentException("jam.logic.execution.max-actions must be positive");
            }
        }
    }
}
