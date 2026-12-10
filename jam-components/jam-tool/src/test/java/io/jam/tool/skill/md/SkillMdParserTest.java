package io.jam.tool.skill.md;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Malformed SKILL.md scenarios: the eight rejection classes from the chapter plus the two
 * tolerated shapes (unknown fields ignored, broken metadata entries skipped with warnings).
 * Every rejection must carry a concrete reason.
 */
class SkillMdParserTest {

    @TempDir
    Path root;

    @Test
    void validSkillParsesAllFields() throws IOException {
        Path file = writeSkill("pv-ticket-triage", """
                ---
                name: pv-ticket-triage
                description: 光伏组件缺陷工单分诊
                license: Apache-2.0
                compatibility: python 3.10+
                metadata:
                  owner: asset-management-team
                  version: "1.0"
                allowed-tools: load_skill read_skill_resource run_skill_script
                ---

                # 分诊流程

                第一步。
                """);
        SkillMdParser.Result result = new SkillMdParser().parse(file);
        assertTrue(result.success(), result.error());
        SkillMd skill = result.skill();
        assertEquals("pv-ticket-triage", skill.name());
        assertEquals("光伏组件缺陷工单分诊", skill.description());
        assertEquals("Apache-2.0", skill.license());
        assertEquals("python 3.10+", skill.compatibility());
        assertEquals("asset-management-team", skill.metadata().get("owner"));
        assertEquals("1.0", skill.metadata().get("version"));
        assertEquals(List.of("load_skill", "read_skill_resource", "run_skill_script"),
                skill.allowedTools());
        assertTrue(skill.body().contains("# 分诊流程"));
        assertTrue(result.warnings().isEmpty());
    }

    @Test
    void uppercaseIdentityFieldIsRejected() throws IOException {
        Path file = writeSkill("demo", "---\nName: demo\ndescription: d\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "小写");
    }

    @Test
    void duplicateIdentityFieldIsRejected() throws IOException {
        Path file = writeSkill("demo", "---\nname: demo\nname: demo\ndescription: d\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "重复出现");
    }

    @Test
    void scalarFieldWithCollectionValueIsRejected() throws IOException {
        Path file = writeSkill("demo", "---\nname: [a, b]\ndescription: d\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "集合值");
    }

    @Test
    void unclosedFrontmatterIsRejected() throws IOException {
        Path file = writeSkill("demo", "---\nname: demo\ndescription: d\nbody without closing\n");
        assertRejectedWith(parseStrict(file), "未闭合");
    }

    @Test
    void nameMustMatchParentDirectory() throws IOException {
        Path file = writeSkill("alpha", "---\nname: beta\ndescription: d\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "同名");
    }

    @Test
    void illegalNameCharactersAreRejected() throws IOException {
        for (String bad : List.of("pv_ticket", "-lead", "trail-", "a--b", "UPPER")) {
            Path file = writeSkill("demo", "---\nname: " + bad + "\ndescription: d\n---\nbody\n");
            assertRejectedWith(parseStrict(file), "不合法");
        }
    }

    @Test
    void overlongNameIsRejected() throws IOException {
        String longName = "a".repeat(65);
        Path file = writeSkill("demo", "---\nname: " + longName + "\ndescription: d\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "64");
    }

    @Test
    void overlongDescriptionIsRejected() throws IOException {
        Path file = writeSkill("demo", "---\nname: demo\ndescription: " + "长".repeat(1025) + "\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "1024");
    }

    @Test
    void missingDescriptionIsRejected() throws IOException {
        Path file = writeSkill("demo", "---\nname: demo\n---\nbody\n");
        assertRejectedWith(parseStrict(file), "description");
    }

    @Test
    void missingFrontmatterIsRejected() throws IOException {
        Path file = writeSkill("demo", "just a body, no frontmatter at all\n");
        assertRejectedWith(parseStrict(file), "frontmatter");
    }

    @Test
    void unknownTopLevelFieldsAreIgnoredForForwardCompatibility() throws IOException {
        Path file = writeSkill("demo", """
                ---
                name: demo
                description: d
                x-future-field: whatever
                another-new:
                  nested: ignored too
                ---
                body
                """);
        SkillMdParser.Result result = new SkillMdParser().parse(file);
        assertTrue(result.success(), result.error());
        assertEquals("demo", result.skill().name());
    }

    @Test
    void brokenMetadataEntriesAreSkippedWithWarnings() throws IOException {
        Path file = writeSkill("demo", """
                ---
                name: demo
                description: d
                metadata:
                  owner: team-a
                  not-a-pair
                  owner: team-b
                  bad: [list]
                ---
                body
                """);
        SkillMdParser.Result result = new SkillMdParser().parse(file);
        assertTrue(result.success(), result.error());
        assertEquals("team-a", result.skill().metadata().get("owner"), "重复键保留第一个值");
        assertEquals(1, result.skill().metadata().size());
        assertEquals(3, result.warnings().size(), "三条坏条目各记一条警告");
    }

    @Test
    void longBodyWarnsButStaysLoadable() throws IOException {
        String body = String.join("\n", java.util.Collections.nCopies(501, "一行"));
        Path file = writeSkill("demo", "---\nname: demo\ndescription: d\n---\n" + body + "\n");
        SkillMdParser.Result result = new SkillMdParser().parse(file);
        assertTrue(result.success(), result.error());
        assertEquals(501, result.skill().bodyLineCount());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("500")));
    }

    @Test
    void lenientFallsBackToDirectoryNameWhenNameMissingOrMismatched() throws IOException {
        Path missing = writeSkill("community-one", "---\ndescription: d\n---\nbody\n");
        SkillMdParser.Result missingResult = new SkillMdParser().parse(missing);
        assertTrue(missingResult.success(), missingResult.error());
        assertEquals("community-one", missingResult.skill().name());
        assertTrue(missingResult.warnings().stream().anyMatch(w -> w.contains("兜底")));

        Path mismatch = writeSkill("community-two", "---\nname: other\ndescription: d\n---\nbody\n");
        SkillMdParser.Result mismatchResult = new SkillMdParser().parse(mismatch);
        assertTrue(mismatchResult.success(), mismatchResult.error());
        assertEquals("community-two", mismatchResult.skill().name(), "目录名是身份源");
        assertTrue(mismatchResult.warnings().stream().anyMatch(w -> w.contains("不一致")));
    }

    @Test
    void lenientSynthesizesDescriptionFromBodyFirstParagraph() throws IOException {
        Path file = writeSkill("demo", """
                ---
                name: demo
                ---

                # 光伏分诊

                收到缺陷工单后判定缺陷类型并给出派单建议。第二句说明。

                ## 其它标题
                """);
        SkillMdParser.Result result = new SkillMdParser().parse(file);
        assertTrue(result.success(), result.error());
        assertEquals("收到缺陷工单后判定缺陷类型并给出派单建议。第二句说明。",
                result.skill().description());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("首段")));
    }

    @Test
    void lenientTruncatesOversizeDescriptionAndStructuralIssuesWarn() throws IOException {
        Path file = writeSkill("demo", "---\nname: demo\nName: ignored\ndescription: "
                + "长".repeat(1200) + "\nextra: [skipped, but]\n---\nbody\n");
        SkillMdParser.Result result = new SkillMdParser().parse(file);
        assertTrue(result.success(), result.error());
        assertEquals(1024, result.skill().description().length());
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("小写")));
        assertTrue(result.warnings().stream().anyMatch(w -> w.contains("截断")));
    }

    @Test
    void lenientTreatsMissingOrUnclosedFrontmatterAsBody() throws IOException {
        Path noFrontmatter = writeSkill("plain-body", "# 标题\n\n直接就是正文。\n");
        SkillMdParser.Result plain = new SkillMdParser().parse(noFrontmatter);
        assertTrue(plain.success(), plain.error());
        assertEquals("plain-body", plain.skill().name());
        assertEquals("直接就是正文。", plain.skill().description());

        Path unclosed = writeSkill("unclosed-body", "---\nname: whatever\ndescription: d\n# 正文标题\n正文第一段。\n");
        SkillMdParser.Result unclosedResult = new SkillMdParser().parse(unclosed);
        assertTrue(unclosedResult.success(), unclosedResult.error());
        assertEquals("unclosed-body", unclosedResult.skill().name(), "目录名是身份源");
        assertEquals("d", unclosedResult.skill().description(), "frontmatter 字段被尽力恢复");
    }

    private static SkillMdParser.Result parseStrict(Path file) {
        return new SkillMdParser(SkillMdParser.Mode.STRICT).parse(file);
    }

    private Path writeSkill(String dirName, String content) throws IOException {
        Path dir = Files.createDirectories(root.resolve(dirName));
        Path file = dir.resolve("SKILL.md");
        Files.writeString(file, content);
        return file;
    }

    private static void assertRejectedWith(SkillMdParser.Result result, String reasonPart) {
        assertFalse(result.success(), "应当被拒绝");
        assertNotNull(result.error());
        assertTrue(result.error().contains(reasonPart),
                "拒绝理由应包含「" + reasonPart + "」，实际：" + result.error());
    }
}
