package io.jam.bootstrap;

import io.jam.bootstrap.assembly.ComponentAssembler;
import io.jam.config.ConfigLoader;
import io.jam.config.JamConfig;

import java.nio.file.Path;

/**
 * Public entry point: builds and starts a Jam application from configuration.
 */
public final class JamBootstrap {

    private JamBootstrap() {
    }

    public static JamApplication start(JamConfig config) {
        return new ComponentAssembler().assemble(config);
    }

    public static JamApplication startFromClasspath(String resource) {
        return start(ConfigLoader.loadFromClasspath(resource));
    }

    public static JamApplication start(Path configPath) {
        return start(ConfigLoader.load(configPath));
    }
}
