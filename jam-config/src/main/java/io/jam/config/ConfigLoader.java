package io.jam.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import io.jam.common.exception.JamException;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads YAML configuration into {@link JamConfig}.
 */
public final class ConfigLoader {

    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory())
            .findAndRegisterModules()
            .setPropertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private ConfigLoader() {
    }

    public static JamConfig defaults() {
        return new JamConfig();
    }

    public static JamConfig load(InputStream input) {
        if (input == null) {
            return defaults();
        }
        try {
            JsonNode root = YAML.readTree(input);
            JsonNode jam = root.path("jam");
            return YAML.treeToValue(jam.isMissingNode() ? root : jam, JamConfig.class);
        } catch (Exception e) {
            throw new JamException("Failed to parse YAML configuration", e);
        }
    }

    public static JamConfig load(Path path) {
        if (path == null || !Files.exists(path)) {
            return defaults();
        }
        try (InputStream input = Files.newInputStream(path)) {
            return load(input);
        } catch (Exception e) {
            throw new JamException("Failed to read configuration from " + path, e);
        }
    }

    public static JamConfig loadFromClasspath(String resource) {
        try (InputStream input = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            return load(input);
        } catch (Exception e) {
            throw new JamException("Failed to read classpath configuration " + resource, e);
        }
    }
}
