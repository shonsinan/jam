package io.jam.tool.skill;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.jam.tool.Tool;
import io.jam.tool.ToolCall;
import io.jam.tool.ToolContext;
import io.jam.tool.ToolDescriptor;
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
import java.util.List;
import java.util.Map.Entry;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Discovers skills declared as YAML manifests on the classpath. Skills are passive tools.
 */
public class SkillToolProvider implements ToolProvider {

    private static final Logger LOG = LoggerFactory.getLogger(SkillToolProvider.class);

    private final ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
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
                    loadFromDirectory(Paths.get(url.toURI()), manifests);
                } else if ("jar".equals(url.getProtocol())) {
                    loadFromJar(url, manifests);
                }
            }
        } catch (Exception e) {
            LOG.warn("Failed to scan skills", e);
        }
        return manifests;
    }

    private void loadFromDirectory(Path directory, List<SkillManifest> manifests) throws IOException {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.yaml")) {
            for (Path path : stream) {
                manifests.add(mapper.readValue(Files.readAllBytes(path), SkillManifest.class));
            }
        }
    }

    private void loadFromJar(URL url, List<SkillManifest> manifests) throws IOException {
        JarURLConnection connection = (JarURLConnection) url.openConnection();
        String prefix = connection.getEntryName() == null ? "skills" : connection.getEntryName();
        try (JarFile jar = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix + "/")
                        && entry.getName().endsWith(".yaml")) {
                    try (var input = jar.getInputStream(entry)) {
                        manifests.add(mapper.readValue(input, SkillManifest.class));
                    }
                }
            }
        }
    }

    private final class SkillTool implements Tool {

        private final SkillManifest manifest;
        private final String parametersJson;

        private SkillTool(SkillManifest manifest) {
            this.manifest = manifest;
            String json;
            try {
                json = mapper.writeValueAsString(manifest.parameters);
            } catch (Exception e) {
                json = "{}";
            }
            this.parametersJson = json;
        }

        @Override
        public ToolDescriptor descriptor() {
            return ToolDescriptor.of(manifest.name, manifest.description, parametersJson);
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
