package io.jam.tool.skill.md;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Discovers skills under a root directory: a directory containing SKILL.md at depth 1 or 2 is a
 * skill, skill directories are not descended further, and a malformed skill lands in the failure
 * list with its reason instead of breaking the whole batch. Resources and scripts are collected
 * by extension whitelist at depth up to 2 inside the skill; anything else is ignored.
 *
 * <p>Discovery is lenient by default so community skills degrade instead of disappearing;
 * pass {@link SkillMdParser.Mode#STRICT} for spec-exact loading.
 */
public final class SkillDiscovery {

    public static final Set<String> RESOURCE_EXTENSIONS = Set.of(
            ".md", ".json", ".yaml", ".yml", ".csv", ".xml", ".txt");
    public static final Set<String> SCRIPT_EXTENSIONS = Set.of(
            ".py", ".js", ".sh", ".ps1", ".cs", ".csx");
    private static final int MAX_DEPTH = 2;

    private static final Logger LOG = LoggerFactory.getLogger(SkillDiscovery.class);

    private final SkillMdParser parser;

    /** Lenient discovery, the runtime loading default. */
    public SkillDiscovery() {
        this(SkillMdParser.Mode.LENIENT);
    }

    public SkillDiscovery(SkillMdParser.Mode mode) {
        this.parser = new SkillMdParser(mode);
    }

    /** One discovered skill with its whitelisted asset lists, paths relative to the skill dir. */
    public record DiscoveredSkill(SkillMd skillMd, List<String> resources, List<String> scripts) {

        public String name() {
            return skillMd.name();
        }
    }

    /** A skill that failed to load; discovery continues with the remaining skills. */
    public record SkillFailure(String path, String reason) {
    }

    /** Discovery outcome: usable skills, per-skill failures and non-whitelisted files. */
    public record Result(List<DiscoveredSkill> skills, List<SkillFailure> failures,
            List<String> ignored) {
    }

    public Result discover(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return new Result(List.of(), List.of(), List.of());
        }
        List<Path> skillDirs = new ArrayList<>();
        collectSkillDirs(root, 1, skillDirs);
        Collections.sort(skillDirs);

        List<DiscoveredSkill> skills = new ArrayList<>();
        List<SkillFailure> failures = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        for (Path dir : skillDirs) {
            Path skillMdFile = dir.resolve("SKILL.md");
            SkillMdParser.Result parsed = parser.parse(skillMdFile);
            if (!parsed.success()) {
                failures.add(new SkillFailure(relative(root, skillMdFile), parsed.error()));
                LOG.warn("skill at {} rejected: {}", relative(root, skillMdFile), parsed.error());
                continue;
            }
            skills.add(inspect(parsed.skill(), ignored));
        }
        skills.sort(Comparator.comparing(DiscoveredSkill::name));
        return new Result(List.copyOf(skills), List.copyOf(failures), List.copyOf(ignored));
    }

    /** Collects the asset lists of one already-parsed skill. */
    public DiscoveredSkill inspect(SkillMd skillMd) {
        return inspect(skillMd, new ArrayList<>());
    }

    private DiscoveredSkill inspect(SkillMd skillMd, List<String> ignored) {
        List<String> resources = new ArrayList<>();
        List<String> scripts = new ArrayList<>();
        collectAssets(skillMd.directory(), skillMd.directory(), 0, resources, scripts, ignored);
        Collections.sort(resources);
        Collections.sort(scripts);
        return new DiscoveredSkill(skillMd, List.copyOf(resources), List.copyOf(scripts));
    }

    private void collectSkillDirs(Path dir, int depth, List<Path> out) {
        if (depth > MAX_DEPTH) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                if (!Files.isDirectory(child)) {
                    continue;
                }
                if (Files.isRegularFile(child.resolve("SKILL.md"))) {
                    // A directory is either a skill or a grouping directory, never both.
                    out.add(child);
                } else if (depth < MAX_DEPTH) {
                    collectSkillDirs(child, depth + 1, out);
                }
            }
        } catch (IOException e) {
            LOG.warn("skill discovery cannot scan {}: {}", dir, e.getMessage());
        }
    }

    private void collectAssets(Path skillDir, Path dir, int depth, List<String> resources,
            List<String> scripts, List<String> ignored) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                if (Files.isDirectory(child)) {
                    if (depth < MAX_DEPTH) {
                        collectAssets(skillDir, child, depth + 1, resources, scripts, ignored);
                    }
                    continue;
                }
                String relative = relative(skillDir, child);
                if (relative.equals("SKILL.md")) {
                    continue;
                }
                String ext = extension(child.getFileName().toString());
                if (RESOURCE_EXTENSIONS.contains(ext)) {
                    resources.add(relative);
                } else if (SCRIPT_EXTENSIONS.contains(ext)) {
                    scripts.add(relative);
                } else {
                    ignored.add(skillDir.getFileName() + "/" + relative);
                }
            }
        } catch (IOException e) {
            LOG.warn("skill discovery cannot scan {}: {}", dir, e.getMessage());
        }
    }

    private static String extension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot).toLowerCase(java.util.Locale.ROOT);
    }

    private static String relative(Path base, Path path) {
        return base.relativize(path).toString().replace('\\', '/');
    }
}
