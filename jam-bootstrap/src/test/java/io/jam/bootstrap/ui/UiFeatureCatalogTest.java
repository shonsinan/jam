package io.jam.bootstrap.ui;

import io.jam.config.UiFeatureConfig;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolResult;
import io.jam.tool.ToolUi;
import io.jam.ui.UiFeature;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiFeatureCatalogTest {

    @Test
    void ignoresToolsWithoutUiDeclaration() {
        UiFeatureCatalog catalog = UiFeatureCatalog.fromTools(List.of(tool("calculator", null)));

        assertTrue(catalog.features().isEmpty());
        assertNull(catalog.allowedTools(List.of(), List.of("calculator")));
    }

    @Test
    void derivesFeatureFromToolDeclarationAndGatesToolUntilActivated() {
        UiFeatureCatalog catalog = UiFeatureCatalog.fromTools(List.of(
                tool("calculator", null),
                tool("web_search", ToolUi.triggered("联网搜索", "globe", "开启后可用", 10))));

        List<UiFeature> features = catalog.features();
        assertEquals(1, features.size());
        assertEquals("web_search", features.get(0).id());
        assertEquals("联网搜索", features.get(0).label());
        assertEquals("globe", features.get(0).icon());
        assertEquals(List.of("web_search"), features.get(0).tools());

        assertEquals(Set.of("calculator"),
                catalog.allowedTools(List.of(), List.of("calculator", "web_search")));
        assertEquals(Set.of("calculator", "web_search"),
                catalog.allowedTools(List.of("web_search"), List.of("calculator", "web_search")));
    }

    @Test
    void configOverridesPresentationButKeepsToolGating() {
        UiFeatureConfig override = new UiFeatureConfig();
        override.id = "web_search";
        override.label = "查资料";
        override.icon = "search";
        override.order = 1;

        UiFeatureCatalog catalog = UiFeatureCatalog.fromTools(List.of(
                tool("weather", null),
                tool("web_search", ToolUi.triggered("联网搜索", "globe", "开启后可用", 10))),
                List.of(override));

        UiFeature feature = catalog.features().get(0);
        assertEquals("web_search", feature.id());
        assertEquals("查资料", feature.label());
        assertEquals("search", feature.icon());
        assertTrue(feature.requiresActivation());
        assertEquals(Set.of("weather"),
                catalog.allowedTools(List.of(), List.of("weather", "web_search")));
    }

    @Test
    void configWithoutToolDeclarationCreatesStandaloneFeature() {
        UiFeatureConfig override = new UiFeatureConfig();
        override.id = "calculator";
        override.tools = List.of("calculator");

        UiFeatureCatalog catalog = UiFeatureCatalog.fromTools(
                List.of(tool("calculator", null)), List.of(override));

        assertEquals(List.of("calculator"),
                catalog.features().stream().map(UiFeature::id).toList());
        assertEquals(Set.of(), catalog.allowedTools(List.of(), List.of("calculator")));
        assertEquals(Set.of("calculator"),
                catalog.allowedTools(List.of("calculator"), List.of("calculator")));
    }

    @Test
    void sortsByOrderAndListsDefaultActiveFeatures() {
        UiFeatureCatalog catalog = UiFeatureCatalog.fromTools(List.of(
                tool("web_search", ToolUi.triggered("联网搜索", "globe", "", 10)),
                tool("file_read", ToolUi.onByDefault("文件解析", "file", "", 20))));

        assertEquals(List.of("web_search", "file_read"),
                catalog.features().stream().map(UiFeature::id).toList());
        assertEquals(List.of("file_read"), catalog.defaultActiveFeatures());
    }

    private Tool tool(String name, ToolUi ui) {
        return new Tool() {
            @Override
            public ToolDescriptor descriptor() {
                return ToolDescriptor.of(name, "", "{}");
            }

            @Override
            public ToolUi ui() {
                return ui;
            }

            @Override
            public ToolResult call(ToolCall call, ToolContext context) {
                return ToolResult.ok("");
            }
        };
    }
}
