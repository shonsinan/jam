package io.jam.tool.skill;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * YAML skill loading is failure-isolating and degrading: a malformed manifest is skipped, an
 * invalid permission falls back to read, a side-effecting skill without idempotency is forced
 * idempotent, and duplicate names keep the first registration.
 */
class SkillToolProviderRobustnessTest {

    @TempDir
    Path dir;

    @Test
    void malformedManifestIsSkippedWithoutBreakingOthers() throws IOException {
        yaml("good.yaml", """
                name: good
                description: works
                parameters:
                  type: object
                  properties:
                    input:
                      type: string
                      default: ""
                responseTemplate: "ok: {input}"
                """);
        yaml("broken.yaml", "name: [unclosed\n");

        List<SkillManifest> manifests = new SkillToolProvider().loadFromDirectory(dir);
        assertEquals(1, manifests.size());
        assertEquals("good", manifests.get(0).name);
    }

    @Test
    void invalidPermissionFallsBackToRead() throws IOException {
        yaml("bad.yaml", """
                name: bad
                description: d
                permission: banana
                responseTemplate: "x"
                """);
        List<SkillManifest> manifests = new SkillToolProvider().loadFromDirectory(dir);
        assertEquals(1, manifests.size());
        assertEquals("read", manifests.get(0).permission);
    }

    @Test
    void sideEffectingSkillWithoutIdempotencyIsForcedIdempotent() throws IOException {
        yaml("writer.yaml", """
                name: writer
                description: d
                permission: write
                responseTemplate: "x"
                """);
        List<SkillManifest> manifests = new SkillToolProvider().loadFromDirectory(dir);
        assertEquals(1, manifests.size());
        assertTrue(manifests.get(0).idempotent, "missing idempotency must be forced, not fatal");
        assertEquals("write", manifests.get(0).permission);
    }

    @Test
    void duplicateNamesKeepTheFirstRegistration() throws IOException {
        yaml("a.yaml", """
                name: dup
                description: first
                responseTemplate: "first"
                """);
        yaml("b.yaml", """
                name: dup
                description: second
                responseTemplate: "second"
                """);
        List<SkillManifest> manifests = new SkillToolProvider().loadFromDirectory(dir);
        assertEquals(1, manifests.size());
        assertEquals("first", manifests.get(0).description);
    }

    @Test
    void missingNameIsSkipped() throws IOException {
        yaml("noname.yaml", "description: d\nresponseTemplate: x\n");
        assertTrue(new SkillToolProvider().loadFromDirectory(dir).isEmpty());
    }

    private void yaml(String fileName, String content) throws IOException {
        Files.writeString(dir.resolve(fileName), content);
    }
}
