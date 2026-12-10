package io.jam.tool.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
import io.jam.tool.ToolPermission;
import io.jam.tool.ToolProvider;
import io.jam.tool.ToolResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Map.Entry;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Discovers skills declared as YAML manifests on the classpath. Skills are passive tools.
 *
 * <p>Loading is failure-isolating and degrading: one malformed manifest is skipped with a
 * warning instead of taking down the whole scan; invalid values (unknown permission, missing
 * idempotency on a side-effecting skill) fall back to safe defaults with a warning instead of
 * failing the tool registry index build.
 */
public class SkillToolProvider implements ToolProvider {

    private static final Logger LOG = LoggerFactory.getLogger(SkillToolProvider.class);

    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
    private final ObjectMapper jsonMapper = new ObjectMapper();
    private volatile List<Tool> tools;

    @Override
    public String name() {
        return "skill";
    }

    @Override
    public List<Tool> tools() {
        List<Tool> current = tools;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (tools == null) {
                List<Tool> loaded = new ArrayList<>();
                for (SkillManifest manifest : loadManifests()) {
                    loaded.add(new SkillTool(manifest));
                }
                tools = List.copyOf(loaded);
            }
            return tools;
        }
    }

    private List<SkillManifest> loadManifests() {
        List<SkillManifest> manifests = new ArrayList<>();
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        try {
            Enumeration<URL> urls = classLoader.getResources("skills");
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                if ("file".equals(url.getProtocol())) {
                    manifests.addAll(loadFromDirectory(Paths.get(url.toURI())));
                } else if ("jar".equals(url.getProtocol())) {
                    manifests.addAll(loadFromJar(url));
                }
            }
        } catch (Exception e) {
            LOG.warn("Failed to scan skills", e);
        }
        return manifests;
    }

    /** Loads every valid manifest in one directory; malformed files are skipped, not fatal. */
    List<SkillManifest> loadFromDirectory(Path directory) throws IOException {
        List<SkillManifest> manifests = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.yaml")) {
            for (Path path : stream) {
                try {
                    SkillManifest manifest = mapper.readValue(Files.readAllBytes(path), SkillManifest.class);
                    if (accept(manifest, path.getFileName().toString(), seen)) {
                        manifests.add(manifest);
                    }
                } catch (Exception e) {
                    LOG.warn("Skipping malformed skill {}: {}", path.getFileName(), e.getMessage());
                }
            }
        }
        return manifests;
    }

    private List<SkillManifest> loadFromJar(URL url) throws IOException {
        List<SkillManifest> manifests = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JarURLConnection connection = (JarURLConnection) url.openConnection();
        String prefix = connection.getEntryName() == null ? "skills" : connection.getEntryName();
        try (JarFile jar = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix + "/")
                        && entry.getName().endsWith(".yaml")) {
                    try (var input = jar.getInputStream(entry)) {
                        SkillManifest manifest = mapper.readValue(input, SkillManifest.class);
                        String source = entry.getName().substring(prefix.length() + 1);
                        if (accept(manifest, source, seen)) {
                            manifests.add(manifest);
                        }
                    } catch (Exception e) {
                        LOG.warn("Skipping malformed skill {}: {}", entry.getName(), e.getMessage());
                    }
                }
            }
        }
        return manifests;
    }

    /**
     * Validates one manifest and degrades unsafe values: invalid permissions fall back to read,
     * side-effecting skills without idempotency are forced idempotent — both with a warning, so a
     * bad skill never breaks the whole tool registry at index time.
     */
    private boolean accept(SkillManifest manifest, String source, Set<String> seen) {
        if (manifest.name == null || manifest.name.isBlank()) {
            LOG.warn("Skipping skill {}: missing name", source);
            return false;
        }
        if (!seen.add(manifest.name)) {
            LOG.warn("Skipping skill {}: duplicate name '{}'", source, manifest.name);
            return false;
        }
        try {
            ToolPermission.parse(manifest.permission);
        } catch (IllegalArgumentException e) {
            LOG.warn("Skill '{}': invalid permission '{}', falling back to read",
                    manifest.name, manifest.permission);
            manifest.permission = "read";
        }
        if (!"read".equalsIgnoreCase(manifest.permission) && !manifest.idempotent) {
            LOG.warn("Skill '{}': side-effecting skill without idempotent=true; forcing idempotent",
                    manifest.name);
            manifest.idempotent = true;
        }
        if (manifest.description == null) {
            manifest.description = "";
        }
        return true;
    }

    private final class SkillTool implements Tool {

        private final SkillManifest manifest;
        private final String parametersJson;

        private SkillTool(SkillManifest manifest) {
            this.manifest = manifest;
            String json;
            try {
                json = jsonMapper.writeValueAsString(manifest.parameters);
            } catch (Exception e) {
                json = "{}";
            }
            this.parametersJson = json;
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of(manifest.name, manifest.description, parametersJson,
                    ToolPermission.parse(manifest.permission), manifest.idempotent);
        }

        @Override
        public ToolResult call(ToolCall call, ToolContext context) {
            String input = "";
            if (call.arguments().containsKey("input")) {
                input = String.valueOf(call.arguments().get("input"));
            } else if (!call.arguments().isEmpty()) {
                for (Entry<String, Object> entry : call.arguments().entrySet()) {
                    input = String.valueOf(entry.getValue());
                    break;
                }
            }
            String template = manifest.responseTemplate == null ? "" : manifest.responseTemplate;
            return ToolResult.ok(template.replace("{input}", input));
        }
    }
}
