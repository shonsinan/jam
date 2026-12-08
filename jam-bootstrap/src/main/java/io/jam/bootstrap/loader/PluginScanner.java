package io.jam.bootstrap.loader;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Scans the extension directory for plugin jars.
 */
public final class PluginScanner {

    private static final Logger LOG = LoggerFactory.getLogger(PluginScanner.class);

    private PluginScanner() {
    }

    public static URL[] scan(String directory) {
        if (directory == null || directory.isBlank()) {
            return new URL[0];
        }
        Path dir = Paths.get(directory);
        if (!Files.isDirectory(dir)) {
            return new URL[0];
        }
        List<URL> urls = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.jar")) {
            for (Path jar : stream) {
                urls.add(jar.toUri().toURL());
                LOG.info("Discovered plugin jar {}", jar);
            }
        } catch (Exception e) {
            LOG.warn("Failed to scan plugin directory {}", directory, e);
        }
        return urls.toArray(new URL[0]);
    }
}
