package io.jam.tool.skill.md;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Install scenarios: local directories, local and remote zip archives, validation on the way in,
 * no-overwrite semantics and uninstall.
 */
class SkillInstallerTest {

    @TempDir
    Path workspace;
    Path root;

    SkillInstaller installer() {
        root = workspace.resolve("root");
        return new SkillInstaller(root);
    }

    @Test
    void installsLocalDirectoryWithAssets() throws IOException {
        Path source = skillDir("pv-triage", "references/RULES.md", "# rules");

        SkillInstaller.InstallResult result = installer().install(source.toString());

        assertTrue(result.success(), result.error());
        assertEquals(List.of("pv-triage"), result.installed());
        assertTrue(Files.exists(root.resolve("pv-triage/SKILL.md")));
        assertTrue(Files.exists(root.resolve("pv-triage/references/RULES.md")));
        assertEquals(List.of("pv-triage"), installer().list());
    }

    @Test
    void invalidSkillIsRejectedWithReason() throws IOException {
        Path source = workspace.resolve("mismatch");
        Files.createDirectories(source);
        Files.writeString(source.resolve("SKILL.md"), "---\nname: other\ndescription: d\n---\nbody\n");

        SkillInstaller.InstallResult result = installer().install(source.toString());

        assertFalse(result.success());
        assertTrue(result.error().contains("同名"), result.error());
        assertTrue(Files.list(root).findAny().isEmpty(), "nothing may land in the root");
    }

    @Test
    void reinstallIsSkippedNotOverwritten() throws IOException {
        Path source = skillDir("pv-triage");
        SkillInstaller installer = installer();
        assertTrue(installer.install(source.toString()).success());
        Files.writeString(source.resolve("SKILL.md"), "---\nname: pv-triage\ndescription: changed\n---\nbody\n");

        SkillInstaller.InstallResult second = installer.install(source.toString());

        assertTrue(second.success(), second.error());
        assertTrue(second.installed().isEmpty());
        assertEquals(1, second.skipped().size());
        assertFalse(Files.readString(root.resolve("pv-triage/SKILL.md")).contains("changed"),
                "existing target must keep the first copy");
    }

    @Test
    void installsLocalZipArchive() throws IOException {
        Path source = skillDir("zipped-skill", "scripts/run.py", "print(1)");
        Path zip = zip(workspace.resolve("zipped-skill"));

        SkillInstaller.InstallResult result = installer().install(zip.toString());

        assertTrue(result.success(), result.error());
        assertEquals(List.of("zipped-skill"), result.installed());
        assertTrue(Files.exists(root.resolve("zipped-skill/scripts/run.py")));
    }

    @Test
    void installsZipDownloadedFromUrl() throws Exception {
        Path source = skillDir("remote-skill", "references/GUIDE.md", "# guide");
        byte[] archive = zipBytes(source);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/skill.zip", exchange -> {
            exchange.sendResponseHeaders(200, archive.length);
            exchange.getResponseBody().write(archive);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/skill.zip";
            SkillInstaller.InstallResult result = installer().install(url);
            assertTrue(result.success(), result.error());
            assertEquals(List.of("remote-skill"), result.installed());
            assertTrue(Files.exists(root.resolve("remote-skill/references/GUIDE.md")));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void zipSlipEntriesAreRejected() throws IOException {
        Path zip = workspace.resolve("evil.zip");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("../evil.txt"));
            out.write("boom".getBytes());
            out.closeEntry();
        }

        SkillInstaller.InstallResult result = installer().install(zip.toString());

        assertFalse(result.success());
        assertTrue(result.error().contains("越界"), result.error());
    }

    @Test
    void lenientInstallerDegradesInsteadOfRefusing() throws IOException {
        Path source = workspace.resolve("loose");
        Files.createDirectories(source);
        Files.writeString(source.resolve("SKILL.md"), "---\ndescription: 只有描述的社区技能\n---\n正文\n");

        SkillInstaller.InstallResult strict = installer().install(source.toString());
        assertFalse(strict.success(), "默认严格模式应拒装");

        SkillInstaller.InstallResult lenient = new SkillInstaller(root, SkillMdParser.Mode.LENIENT)
                .install(source.toString());
        assertTrue(lenient.success(), lenient.error());
        assertEquals(List.of("loose"), lenient.installed());
    }

    @Test
    void uninstallRemovesTheSkill() throws IOException {
        Path source = skillDir("pv-triage");
        SkillInstaller installer = installer();
        installer.install(source.toString());

        assertTrue(installer.uninstall("pv-triage"));
        assertTrue(installer.list().isEmpty());
        assertFalse(installer.uninstall("pv-triage"), "second uninstall is a no-op");
        assertFalse(installer.uninstall("../escape"), "path-style names are refused");
    }

    private Path skillDir(String name, String... extraFiles) throws IOException {
        Path dir = workspace.resolve(name);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("SKILL.md"), """
                ---
                name: %s
                description: d
                ---
                body
                """.formatted(name));
        for (String relative : extraFiles) {
            Path file = dir.resolve(relative);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "# content");
        }
        return dir;
    }

    private Path zip(Path skillDir) throws IOException {
        Path zip = workspace.resolve(skillDir.getFileName() + ".zip");
        Files.write(zip, zipBytes(skillDir));
        return zip;
    }

    private byte[] zipBytes(Path skillDir) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes);
                java.util.stream.Stream<Path> walk = Files.walk(skillDir)) {
            List<Path> paths = walk.filter(p -> !p.equals(skillDir)).toList();
            for (Path path : paths) {
                String name = skillDir.getFileName() + "/" + skillDir.relativize(path).toString()
                        .replace('\\', '/');
                out.putNextEntry(new ZipEntry(Files.isDirectory(path) ? name + "/" : name));
                if (!Files.isDirectory(path)) {
                    out.write(Files.readAllBytes(path));
                }
                out.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
