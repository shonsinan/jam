package io.jam.tool.skill.md;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Skill discovery against a mock directory tree: depth limits for skills and assets, extension
 * whitelists with an ignore list, and failure isolation so one malformed skill never breaks the
 * batch.
 */
class SkillDiscoveryTest {

    @TempDir
    Path root;

    @Test
    void skillsFoundAtDepthOneAndTwoButNotThree() throws IOException {
        skill("alpha");
        skill("group/beta");
        skill("group/deep/gamma");

        SkillDiscovery.Result result = new SkillDiscovery().discover(root);
        List<String> names = result.skills().stream().map(SkillDiscovery.DiscoveredSkill::name).toList();
        assertEquals(List.of("alpha", "beta"), names, "深度 1 与 2 的技能被发现，深度 3 不进入");
        assertTrue(result.failures().isEmpty());
    }

    @Test
    void malformedSkillLandsInFailuresWithoutBreakingOthers() throws IOException {
        skill("alpha");
        Path broken = Files.createDirectories(root.resolve("broken"));
        Files.writeString(broken.resolve("SKILL.md"),
                "---\nname: broken\nname: broken\ndescription: d\n---\nbody\n");

        SkillDiscovery.Result result = new SkillDiscovery(SkillMdParser.Mode.STRICT).discover(root);
        assertEquals(List.of("alpha"), result.skills().stream()
                .map(SkillDiscovery.DiscoveredSkill::name).toList());
        assertEquals(1, result.failures().size());
        assertTrue(result.failures().get(0).path().endsWith("broken/SKILL.md"));
        assertTrue(result.failures().get(0).reason().contains("重复出现"));
    }

    @Test
    void lenientDiscoveryDegradesCommunitySkillsInsteadOfLosingThem() throws IOException {
        Path loose = Files.createDirectories(root.resolve("loose-skill"));
        Files.writeString(loose.resolve("SKILL.md"), """
                ---
                Name: whatever
                description: 能用的社区技能
                ---
                正文。
                """);

        SkillDiscovery.Result result = new SkillDiscovery().discover(root);
        assertTrue(result.failures().isEmpty(), "宽松模式不应拒载社区技能");
        assertEquals(List.of("loose-skill"), result.skills().stream()
                .map(SkillDiscovery.DiscoveredSkill::name).toList());
    }

    @Test
    void assetsAreWhitelistedByExtensionAndDepth() throws IOException {
        Path alpha = skill("alpha");
        file(alpha, "references/DEFECT_TYPES.md", "# 缺陷");
        file(alpha, "references/notes/deep.md", "# 深度 2 内的资源");
        file(alpha, "references/notes/deeper/too-deep.md", "# 深度 3，不进清单");
        file(alpha, "scripts/classify_ticket.py", "print(1)");
        file(alpha, "scripts/utils/helpers.sh", "#!/bin/sh");
        file(alpha, "assets/model.bin", "binary");
        file(alpha, "SKILL.md.bak", "backup");

        SkillDiscovery.Result result = new SkillDiscovery().discover(root);
        SkillDiscovery.DiscoveredSkill alphaSkill = result.skills().get(0);
        assertEquals(List.of("references/DEFECT_TYPES.md", "references/notes/deep.md"),
                alphaSkill.resources());
        assertEquals(List.of("scripts/classify_ticket.py", "scripts/utils/helpers.sh"),
                alphaSkill.scripts());
        assertTrue(result.ignored().contains("alpha/assets/model.bin"));
        assertTrue(result.ignored().contains("alpha/SKILL.md.bak"));
    }

    @Test
    void skillDirectoryIsNotDescendedForNestedSkills() throws IOException {
        Path alpha = skill("alpha");
        skill(alpha, "nested");

        SkillDiscovery.Result result = new SkillDiscovery().discover(root);
        assertEquals(List.of("alpha"), result.skills().stream()
                .map(SkillDiscovery.DiscoveredSkill::name).toList());
    }

    @Test
    void missingRootYieldsAnEmptyResult() {
        SkillDiscovery.Result result = new SkillDiscovery().discover(root.resolve("no-such-dir"));
        assertTrue(result.skills().isEmpty());
        assertTrue(result.failures().isEmpty());
        assertTrue(result.ignored().isEmpty());
    }

    private Path skill(String relativeDir) throws IOException {
        Path dir = Files.createDirectories(root.resolve(relativeDir));
        Files.writeString(dir.resolve("SKILL.md"), """
                ---
                name: %s
                description: d
                ---
                body
                """.formatted(dir.getFileName().toString()));
        return dir;
    }

    private Path skill(Path parent, String dirName) throws IOException {
        Path dir = Files.createDirectories(parent.resolve(dirName));
        Files.writeString(dir.resolve("SKILL.md"), """
                ---
                name: %s
                description: d
                ---
                body
                """.formatted(dirName));
        return dir;
    }

    private void file(Path skillDir, String relative, String content) throws IOException {
        Path path = skillDir.resolve(relative);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
    }
}
