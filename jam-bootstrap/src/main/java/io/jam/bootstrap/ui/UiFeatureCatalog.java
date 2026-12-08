package io.jam.bootstrap.ui;

import io.jam.config.UiFeatureConfig;
import io.jam.tool.Tool;
import io.jam.tool.ToolUi;
import io.jam.ui.UiFeature;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Builds the UI feature list from the tools that are actually loaded. Tools declare their own UI
 * metadata through {@link Tool#ui()}; configuration may override presentation fields but is not the
 * source of truth. Features that require activation keep their tools hidden until the user selects
 * them for a turn.
 */
public class UiFeatureCatalog {

    private final List<UiFeature> features;

    private UiFeatureCatalog(List<UiFeature> features) {
        this.features = List.copyOf(features);
    }

    /**
     * @param tools     tools registered for the agent, each optionally declaring its UI metadata
     * @param overrides optional configuration overrides, matched to tool-declared features by id;
     *                  entries without a matching tool declaration become standalone features
     */
    public static UiFeatureCatalog fromTools(List<Tool> tools, List<UiFeatureConfig> overrides) {
        Map<String, UiFeatureConfig> remaining = new LinkedHashMap<>();
        if (overrides != null) {
            for (UiFeatureConfig override : overrides) {
                if (override != null && notBlank(override.id)) {
                    remaining.put(override.id.trim(), override);
                }
            }
        }

        List<UiFeature> features = new ArrayList<>();
        if (tools != null) {
            for (Tool tool : tools) {
                if (tool == null || tool.ui() == null) {
                    continue;
                }
                String name = tool.descriptor().name();
                features.add(merge(name, tool.ui(), remaining.remove(name)));
            }
        }
        for (UiFeatureConfig override : remaining.values()) {
            features.add(fromOverride(override));
        }
        features.sort(Comparator.comparingInt(UiFeature::order));
        return new UiFeatureCatalog(features);
    }

    public static UiFeatureCatalog fromTools(List<Tool> tools) {
        return fromTools(tools, List.of());
    }

    public List<UiFeature> features() {
        return features;
    }

    public Set<String> toolsOf(String featureId) {
        return features.stream()
                .filter(feature -> feature.id().equals(featureId))
                .flatMap(feature -> feature.tools().stream())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * @param activeFeatures feature ids activated by the user for this turn
     * @param availableTools tools currently registered and globally allowed
     * @return {@code null} when no feature gates tools, otherwise the tools usable for this turn
     */
    public Set<String> allowedTools(Collection<String> activeFeatures, Collection<String> availableTools) {
        Set<String> active = activeFeatures == null ? Set.of() : Set.copyOf(activeFeatures);
        Set<String> hidden = new LinkedHashSet<>();
        boolean gated = false;
        for (UiFeature feature : features) {
            if (!feature.requiresActivation()) {
                continue;
            }
            gated = true;
            if (!active.contains(feature.id())) {
                hidden.addAll(feature.tools());
            }
        }
        if (!gated) {
            return null;
        }
        Set<String> allowed = new LinkedHashSet<>(availableTools);
        allowed.removeAll(hidden);
        return allowed;
    }

    /**
     * @return feature ids that are active by default
     */
    public List<String> defaultActiveFeatures() {
        return features.stream()
                .filter(UiFeature::defaultActive)
                .map(UiFeature::id)
                .toList();
    }

    private static UiFeature merge(String toolName, ToolUi ui, UiFeatureConfig override) {
        String label = override != null && notBlank(override.label) ? override.label.trim()
                : notBlank(ui.label()) ? ui.label() : toolName;
        String icon = override != null && notBlank(override.icon) ? override.icon.trim() : ui.icon();
        String tooltip = override != null && notBlank(override.tooltip) ? override.tooltip : ui.tooltip();
        String placement = override != null && notBlank(override.placement)
                ? override.placement.trim() : ui.placement();
        boolean defaultActive = override != null && override.defaultActive != null
                ? override.defaultActive : ui.defaultActive();
        boolean requiresActivation = override != null && override.requiresActivation != null
                ? override.requiresActivation : ui.requiresActivation();
        int order = override != null && override.order >= 0 ? override.order : ui.order();
        return new UiFeature(toolName, label, icon, tooltip, placement, List.of(toolName),
                defaultActive, requiresActivation, order);
    }

    private static UiFeature fromOverride(UiFeatureConfig config) {
        String id = config.id.trim();
        List<String> tools = config.tools == null || config.tools.isEmpty() ? List.of(id) : config.tools;
        return new UiFeature(id,
                notBlank(config.label) ? config.label.trim() : id,
                notBlank(config.icon) ? config.icon.trim() : "tool",
                config.tooltip == null ? "" : config.tooltip,
                notBlank(config.placement) ? config.placement.trim() : "composer",
                tools,
                Boolean.TRUE.equals(config.defaultActive),
                config.requiresActivation == null || config.requiresActivation,
                config.order >= 0 ? config.order : 100);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }
}
