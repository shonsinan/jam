package io.jam.bootstrap;

import io.jam.bootstrap.JamApplication;
import io.jam.config.JamConfig;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Assembly smoke: a SKILL.md directory configured via {@code jam.skills.root} loads through
 * JamBootstrap — the announce block lands in the system prompt and the runtime tools are
 * registered conditionally.
 */
class MarkdownSkillAssemblyTest {

    @TempDir
    Path skillsRoot;

    @Test
    void configuredSkillRootLoadsWithAnnounceSegmentAndTools() throws Exception {
        Path skill = Files.createDirectories(skillsRoot.resolve("pv-triage"));
        Files.writeString(skill.resolve("SKILL.md"), """
                ---
                name: pv-triage
                description: 光伏组件缺陷工单分诊
                ---

                # 分诊流程

                第一步。
                """);
        Files.createDirectories(skill.resolve("references"));
        Files.writeString(skill.resolve("references/RULES.md"), "# 规则");

        JamConfig config = new JamConfig();
        config.ui.type = "none";
        config.agent.defaultAgent.tools = List.of(); // no allow-list restriction
        config.skills.root = skillsRoot.toString();
        config.skills.mode = "lenient";

        try (JamApplication app = JamBootstrap.start(config)) {
            String systemPrompt = app.getRuntime().getDefinition().getSystemPrompt();
            assertTrue(systemPrompt.contains("可用技能"),
                    "announce block must be appended to the system prompt");
            assertTrue(systemPrompt.contains("pv-triage：光伏组件缺陷工单分诊"));

            ToolResult loaded = app.getToolInvoker().invoke("load_skill",
                    Map.of("skill", "pv-triage"), ToolContext.of("s1"));
            assertTrue(loaded.success(), loaded.error());
            assertTrue(loaded.content().contains("# 分诊流程"));
            assertTrue(loaded.content().contains("references/RULES.md"));
        }
    }

    @Test
    void skillsStayAbsentWithoutRootConfiguration() throws Exception {
        JamConfig config = new JamConfig();
        config.ui.type = "none";
        config.agent.defaultAgent.tools = List.of();

        try (JamApplication app = JamBootstrap.start(config)) {
            ToolResult result = app.getToolInvoker().invoke("load_skill",
                    Map.of("skill", "x"), ToolContext.of("s1"));
            assertFalse(result.success(), "no skills root means no load_skill tool");
        }
    }
}
