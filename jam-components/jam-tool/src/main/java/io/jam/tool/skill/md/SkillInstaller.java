package io.jam.tool.skill.md;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Installs SKILL.md directory skills from a local path or a URL into the default skills root
 * ({@code ~/.jam/skills} unless a root is given). Local sources are skill directories or .zip
 * archives; URL sources must serve a .zip archive. Every install is validated by
 * {@link SkillDiscovery} first: nothing lands in the root without a parseable SKILL.md whose
 * name matches its directory.
 */
public final class SkillInstaller {

    private static final Duration DOWNLOAD_TIMEOUT = Duration.ofSeconds(60);

    private final Path root;
    private final SkillMdParser.Mode mode;
    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    /** Install outcome: names copied into the root, per-skip reasons, or a fatal error. */
    public record InstallResult(List<String> installed, List<String> skipped, String error) {

        public boolean success() {
            return error == null;
        }
    }

    /** Installs with strict validation: the root is a quality gate, bad assets are refused. */
    public SkillInstaller() {
        this(defaultRoot());
    }

    public SkillInstaller(Path root) {
        this(root, SkillMdParser.Mode.STRICT);
    }

    /** Configurable gate: strict refuses spec violations, lenient degrades like the runtime. */
    public SkillInstaller(Path root, SkillMdParser.Mode mode) {
        this.root = root;
        this.mode = mode == null ? SkillMdParser.Mode.STRICT : mode;
    }

    public static Path defaultRoot() {
        return Path.of(System.getProperty("user.home"), ".jam", "skills");
    }

    public Path root() {
        return root;
    }

    /**
     * Installs every valid skill found in the source. Existing targets are skipped, not
     * overwritten.
     */
    public InstallResult install(String source) {
        if (source == null || source.isBlank()) {
            return new InstallResult(List.of(), List.of(), "安装来源为空");
        }
        Path staged = null;
        try {
            Files.createDirectories(root);
            staged = stage(source.trim());
            SkillDiscovery.Result discovered;
            if (Files.isRegularFile(staged.resolve("SKILL.md"))) {
                // A local skill directory points at the skill itself, not at a container root.
                SkillMdParser.Result parsed = new SkillMdParser(mode).parse(staged.resolve("SKILL.md"));
                if (!parsed.success()) {
                    return new InstallResult(List.of(), List.of(),
                            "来源中的技能校验失败：[" + staged + "] " + parsed.error());
                }
                discovered = new SkillDiscovery.Result(
                        List.of(new SkillDiscovery(mode).inspect(parsed.skill())), List.of(), List.of());
            } else {
                discovered = new SkillDiscovery(mode).discover(staged);
            }
            if (!discovered.failures().isEmpty()) {
                return new InstallResult(List.of(), List.of(),
                        "来源中的技能校验失败：" + discovered.failures());
            }
            if (discovered.skills().isEmpty()) {
                return new InstallResult(List.of(), List.of(),
                        "来源中没有合法技能：需要 <目录>/SKILL.md，且 name 与目录同名");
            }
            List<String> installed = new ArrayList<>();
            List<String> skipped = new ArrayList<>();
            for (SkillDiscovery.DiscoveredSkill skill : discovered.skills()) {
                Path target = root.resolve(skill.name());
                if (Files.exists(target)) {
                    skipped.add(skill.name() + "（已存在，先卸载再安装）");
                    continue;
                }
                copyDir(skill.skillMd().directory(), target);
                installed.add(skill.name());
            }
            return new InstallResult(installed, skipped, null);
        } catch (IOException e) {
            return new InstallResult(List.of(), List.of(), "安装失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new InstallResult(List.of(), List.of(), "下载被中断：" + source);
        } finally {
            if (staged != null && staged.getParent() != null
                    && staged.getParent().getFileName().toString().startsWith("jam-skill-")) {
                deleteQuietly(staged.getParent());
            }
        }
    }

    /** Installed skill names under the root, in discovery order. */
    public List<String> list() {
        return new SkillDiscovery().discover(root).skills().stream()
                .map(SkillDiscovery.DiscoveredSkill::name)
                .toList();
    }

    /** Removes one installed skill; refuses path-style names outright. */
    public boolean uninstall(String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\")
                || name.equals(".") || name.equals("..")) {
            return false;
        }
        Path target = root.resolve(name);
        if (!Files.isDirectory(target)) {
            return false;
        }
        deleteQuietly(target);
        return true;
    }

    /** Stages the source into a directory tree: local dir as-is, zip sources extracted to temp. */
    private Path stage(String source) throws IOException, InterruptedException {
        if (source.startsWith("http://") || source.startsWith("https://")) {
            byte[] bytes = http.send(HttpRequest.newBuilder(URI.create(source))
                            .GET().timeout(DOWNLOAD_TIMEOUT).build(),
                    HttpResponse.BodyHandlers.ofByteArray()).body();
            Path temp = Files.createTempDirectory("jam-skill-");
            Path zip = temp.resolve("skill.zip");
            Files.write(zip, bytes);
            Path extracted = Files.createDirectories(temp.resolve("unzipped"));
            unzip(zip, extracted);
            return extracted;
        }
        Path path = Path.of(source);
        if (!Files.exists(path)) {
            throw new IOException("路径不存在：" + source);
        }
        if (Files.isDirectory(path)) {
            return path;
        }
        if (source.toLowerCase(java.util.Locale.ROOT).endsWith(".zip")) {
            Path temp = Files.createTempDirectory("jam-skill-");
            Path extracted = Files.createDirectories(temp.resolve("unzipped"));
            unzip(path, extracted);
            return extracted;
        }
        throw new IOException("仅支持技能目录或 .zip 压缩包：" + source);
    }

    /** Extracts a zip with a zip-slip guard: entries escaping the target are fatal. */
    static void unzip(Path zip, Path targetDir) throws IOException {
        Path normalizedTarget = targetDir.normalize();
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                Path target = targetDir.resolve(entry.getName()).normalize();
                if (!target.startsWith(normalizedTarget)) {
                    throw new IOException("压缩包包含越界路径：" + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                in.closeEntry();
            }
        }
    }

    private static void copyDir(Path source, Path target) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path path : walk.sorted().toList()) {
                Path dest = target.resolve(source.relativize(path).toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(path, dest, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void deleteQuietly(Path path) {
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path p : walk.sorted((a, b) -> b.compareTo(a)).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ignored) {
            // best-effort cleanup of a temp or uninstalled directory
        }
    }
}
