package io.jam.capability.loader;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.capability.api.CapabilityManifest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Reads capability manifests from {@code META-INF/jam-capabilities/*.json}.
 */
public class ManifestReader {

    public static final String DIRECTORY = "META-INF/jam-capabilities";

    private static final Logger LOG = LoggerFactory.getLogger(ManifestReader.class);

    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public List<CapabilityManifest> readAll(ClassLoader classLoader) {
        List<CapabilityManifest> manifests = new ArrayList<>();
        try {
            Enumeration<URL> urls = classLoader.getResources(DIRECTORY);
            while (urls.hasMoreElements()) {
                URL url = urls.nextElement();
                if ("file".equals(url.getProtocol())) {
                    readDirectory(Paths.get(url.toURI()), manifests);
                } else if ("jar".equals(url.getProtocol())) {
                    readJar(url, manifests);
                }
            }
        } catch (Exception e) {
            LOG.warn("Failed to scan capability manifests", e);
        }
        return manifests;
    }

    private void readDirectory(Path directory, List<CapabilityManifest> manifests) throws IOException {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.json")) {
            for (Path path : stream) {
                try (InputStream input = Files.newInputStream(path)) {
                    manifests.add(read(input));
                }
            }
        }
    }

    private void readJar(URL url, List<CapabilityManifest> manifests) throws IOException {
        JarURLConnection connection = (JarURLConnection) url.openConnection();
        String prefix = connection.getEntryName() == null ? DIRECTORY : connection.getEntryName();
        try (JarFile jar = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (!entry.isDirectory() && entry.getName().startsWith(prefix + "/")
                        && entry.getName().endsWith(".json")) {
                    try (InputStream input = jar.getInputStream(entry)) {
                        manifests.add(read(input));
                    }
                }
            }
        }
    }

    public CapabilityManifest read(InputStream input) throws IOException {
        return mapper.readValue(input, CapabilityManifest.class);
    }
}
