package io.jam.tool.skill.md;

import io.jam.tool.DefaultToolInvoker;
import io.jam.tool.Tool;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Progressive-disclosure runtime: conditional registration for the four asset shapes, the
 * announce segment, load/read gates, and the four run_skill_script gates (authorization via
 * the session ceiling, manifest/path, interpreter, idempotency).
 */
class MarkdownSkillProviderTest {

    @TempDir
    Path workspace;

    @Test
    void conditionalRegistrationFollowsAssetShape() throws IOException {
        Path none = workspace.resolve("none");
        skill(none, "s-none");
        assertEquals(List.of("load_skill"), toolNames(new MarkdownSkillProvider(none, mode())));

        Path onlyResources = workspace.resolve("only-resources");
        Path resSkill = skill(onlyResources, "s-res");
        file(resSkill, "references/RULES.md", "# rules");
        assertEquals(List.of("load_skill", "read_skill_resource"),
                toolNames(new MarkdownSkillProvider(onlyResources, mode())));

        Path onlyScripts = workspace.resolve("only-scripts");
        Path scriptSkill = skill(onlyScripts, "s-script");
        file(scriptSkill, "scripts/helper.sh", "#!/bin/sh");
        assertEquals(List.of("load_skill", "run_skill_script"),
                toolNames(new MarkdownSkillProvider(onlyScripts, mode())));

        Path both = workspace.resolve("both");
        Path bothSkill = skill(both, "s-both");
        file(bothSkill, "references/RULES.md", "# rules");
        file(bothSkill, "scripts/run.py", "print('ok')");
        assertEquals(List.of("load_skill", "read_skill_resource", "run_skill_script"),
                toolNames(new MarkdownSkillProvider(both, mode())));
    }

    @Test
    void emptyRootRegistersNothingAndAnnouncesNothing() {
        MarkdownSkillProvider provider = new MarkdownSkillProvider(workspace.resolve("void"), mode());
        assertTrue(provider.tools().isEmpty());
        assertTrue(provider.announceBlock().isEmpty());
    }

    @Test
    void announceBlockListsNameAndDescriptionOnly() throws IOException {
        Path root = workspace.resolve("announce");
        skill(root, "pv-triage", "光伏工单分诊技能");
        MarkdownSkillProvider provider = new MarkdownSkillProvider(root, mode());
        assertTrue(provider.announceBlock().contains("- pv-triage：光伏工单分诊技能"));
        assertFalse(provider.announceBlock().contains("分诊流程"), "正文不得进入通告段");
    }

    @Test
    void loadSkillReturnsBodyLineCountAndAssetLists() throws IOException {
        Path root = workspace.resolve("load");
        Path skill = skill(root, "pv-triage");
        file(skill, "references/DEFECT_TYPES.md", "# 缺陷");
        file(skill, "scripts/classify.py", "print(1)");
        Tool tool = tool(new MarkdownSkillProvider(root, mode()), "load_skill");

        ToolResult result = tool.call(call(Map.of("skill", "pv-triage")), ToolContext.of("s1"));

        assertTrue(result.success(), result.error());
        assertTrue(result.content().contains("# 分诊流程"));
        assertTrue(result.content().contains("资源清单：references/DEFECT_TYPES.md"));
        assertTrue(result.content().contains("脚本清单：scripts/classify.py"));
    }

    @Test
    void loadSkillUnknownNameSuggestsAvailableSkills() throws IOException {
        Path root = workspace.resolve("load-unknown");
        skill(root, "alpha");
        skill(root, "beta");
        Tool tool = tool(new MarkdownSkillProvider(root, mode()), "load_skill");

        ToolResult result = tool.call(call(Map.of("skill", "nope")), ToolContext.of("s1"));

        assertFalse(result.success());
        assertTrue(result.suggestion().contains("alpha"));
        assertTrue(result.suggestion().contains("beta"));
    }

    @Test
    void readResourceServesListedFilesAndRejectsAnythingElse() throws IOException {
        Path root = workspace.resolve("read");
        Path skill = skill(root, "pv-triage");
        file(skill, "references/RULES.md", "# 规则全文");
        MarkdownSkillProvider provider = new MarkdownSkillProvider(root, mode());
        // A file that appears after discovery is by definition outside the manifest listing.
        file(skill, "secret/notes.md", "outside the listing");
        Tool tool = tool(provider, "read_skill_resource");

        ToolResult ok = tool.call(
                call(Map.of("skill", "pv-triage", "path", "references/RULES.md")),
                ToolContext.of("s1"));
        assertTrue(ok.success(), ok.error());
        assertEquals("# 规则全文", ok.content());

        ToolResult unlisted = tool.call(
                call(Map.of("skill", "pv-triage", "path", "secret/notes.md")), ToolContext.of("s1"));
        assertFalse(unlisted.success(), "清单外的文件即使存在也不得读取");
        assertTrue(unlisted.suggestion().contains("references/RULES.md"));

        ToolResult escape = tool.call(
                call(Map.of("skill", "pv-triage", "path", "../escape.md")), ToolContext.of("s1"));
        assertFalse(escape.success());
    }

    @Test
    void scriptGatesRunBeforeAnyProcessStarts() throws IOException {
        Path root = workspace.resolve("gates");
        Path skill = skill(root, "pv-triage");
        file(skill, "scripts/run.py", "print('ok')");
        file(skill, "scripts/legacy.sh", "#!/bin/sh");
        file(skill, "docs/notes.md", "not a script");
        MarkdownSkillProvider provider = new MarkdownSkillProvider(root, mode());
        Tool tool = tool(provider, "run_skill_script");
        ToolContext irreversible = ToolContext.of("s1", ToolPermission.IRREVERSIBLE);

        ToolResult unlisted = tool.call(
                call(Map.of("skill", "pv-triage", "path", "docs/notes.md")), irreversible);
        assertFalse(unlisted.success());
        assertTrue(unlisted.suggestion().contains("scripts/run.py"));

        ToolResult escape = tool.call(
                call(Map.of("skill", "pv-triage", "path", "../run.py")), irreversible);
        assertFalse(escape.success());

        ToolResult unsupported = tool.call(
                call(Map.of("skill", "pv-triage", "path", "scripts/legacy.sh")), irreversible);
        assertFalse(unsupported.success());
        assertTrue(unsupported.error().contains("不支持"), unsupported.error());
        assertTrue(unsupported.suggestion().contains(".py"));
    }

    @Test
    void authorizationGateBlocksScriptUnderReadCeiling() throws IOException {
        Path root = workspace.resolve("authz");
        Path skill = skill(root, "pv-triage");
        file(skill, "scripts/run.py", "print('ok')");
        DefaultToolInvoker invoker = new DefaultToolInvoker();
        invoker.setToolProviders(List.of(new MarkdownSkillProvider(root, mode())));

        ToolResult denied = invoker.invoke("run_skill_script",
                Map.of("skill", "pv-triage", "path", "scripts/run.py"), ToolContext.of("s1"));
        assertFalse(denied.success(), "run_skill_script is irreversible, read ceiling must block it");
        assertTrue(denied.error().contains("irreversible"));

        ToolResult allowed = invoker.invoke("run_skill_script",
                Map.of("skill", "pv-triage", "path", "scripts/run.py"),
                ToolContext.of("s1", ToolPermission.IRREVERSIBLE));
        assertTrue(allowed.success(), allowed.error());
        assertTrue(allowed.content().contains("ok"));
    }

    @Test
    void scriptExecutesCapturesOutputAndExitCodes() throws IOException {
        Assumptions.assumeTrue(pythonAvailable(), "python not on PATH");
        Path root = workspace.resolve("exec");
        Path skill = skill(root, "pv-triage");
        file(skill, "scripts/echo.py", "import sys\nprint('out:' + sys.argv[1])\nprint('err!', file=sys.stderr)");
        file(skill, "scripts/fail.py", "import sys\nprint('bad input', file=sys.stderr)\nsys.exit(2)");
        MarkdownSkillProvider provider = new MarkdownSkillProvider(root, mode());
        Tool tool = tool(provider, "run_skill_script");
        ToolContext ctx = ToolContext.of("s1", ToolPermission.IRREVERSIBLE);

        ToolResult ok = tool.call(call(Map.of(
                "skill", "pv-triage", "path", "scripts/echo.py", "args", List.of("hello"))), ctx);
        assertTrue(ok.success(), ok.error());
        assertTrue(ok.content().contains("out:hello"));
        assertTrue(ok.content().contains("err!"));

        ToolResult failed = tool.call(
                call(Map.of("skill", "pv-triage", "path", "scripts/fail.py")), ctx);
        assertFalse(failed.success());
        assertTrue(failed.error().contains("退出码 2"));
        assertTrue(failed.detail().contains("exit=2"));
    }

    @Test
    void idempotentReplayReturnsFirstResultWithoutRerunning() throws IOException {
        Assumptions.assumeTrue(pythonAvailable(), "python not on PATH");
        Path root = workspace.resolve("idempotent");
        Path skill = skill(root, "pv-triage");
        Path counter = skill.resolve("runs.log");
        file(skill, "scripts/mark.py", """
                from pathlib import Path
                log = Path(__file__).parent.parent / "runs.log"
                n = int(log.read_text()) if log.exists() else 0
                log.write_text(str(n + 1))
                print("run", n + 1)
                """);
        MarkdownSkillProvider provider = new MarkdownSkillProvider(root, mode());
        Tool tool = tool(provider, "run_skill_script");
        Map<String, Object> arguments = Map.of("skill", "pv-triage", "path", "scripts/mark.py");
        ToolContext ctx = ToolContext.of("s1", ToolPermission.IRREVERSIBLE);

        ToolResult first = tool.call(call(arguments), ctx);
        ToolResult second = tool.call(call(arguments), ctx);

        assertTrue(first.success(), first.error());
        assertTrue(second.success(), second.error());
        assertEquals(first.content(), second.content(), "重复提交必须返回第一次的结果");
        assertEquals("1", Files.readString(counter), "脚本只能执行一次");
    }

    @Test
    void timeoutBudgetKillsLongRunningScripts() throws IOException {
        Assumptions.assumeTrue(pythonAvailable(), "python not on PATH");
        Path root = workspace.resolve("timeout");
        Path skill = skill(root, "pv-triage");
        file(skill, "scripts/slow.py", "import time\ntime.sleep(5)\nprint('done')");
        MarkdownSkillProvider provider = new MarkdownSkillProvider(root, mode());
        Tool tool = tool(provider, "run_skill_script");

        long start = System.currentTimeMillis();
        ToolResult result = tool.call(call(Map.of(
                        "skill", "pv-triage", "path", "scripts/slow.py", "timeoutSeconds", 1)),
                ToolContext.of("s1", ToolPermission.IRREVERSIBLE));
        long elapsed = System.currentTimeMillis() - start;

        assertFalse(result.success());
        assertTrue(result.error().contains("超时"), result.error());
        assertTrue(elapsed < 5000, "超时脚本必须在预算内被终止");
    }

    private SkillMdParser.Mode mode() {
        return SkillMdParser.Mode.STRICT;
    }

    private static boolean pythonAvailable() {
        try {
            new ProcessBuilder("python", "--version").start().waitFor();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static List<String> toolNames(MarkdownSkillProvider provider) {
        return provider.tools().stream().map(t -> t.descriptor().name()).toList();
    }

    private static Tool tool(MarkdownSkillProvider provider, String name) {
        return provider.tools().stream()
                .filter(t -> t.descriptor().name().equals(name))
                .findFirst()
                .orElseThrow(() -> new AssertionError("tool not registered: " + name));
    }

    private static io.jam.tool.ToolCall call(Map<String, Object> arguments) {
        return new io.jam.tool.ToolCall("unused", arguments);
    }

    private Path skill(Path root, String name, String description) throws IOException {
        Path dir = Files.createDirectories(root.resolve(name));
        Files.writeString(dir.resolve("SKILL.md"), """
                ---
                name: %s
                description: %s
                ---

                # 分诊流程

                第一步。
                """.formatted(name, description));
        return dir;
    }

    private Path skill(Path root, String name) throws IOException {
        return skill(root, name, "d");
    }

    private void file(Path skillDir, String relative, String content) throws IOException {
        Path path = skillDir.resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }
}
