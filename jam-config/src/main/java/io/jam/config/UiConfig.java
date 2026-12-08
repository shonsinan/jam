package io.jam.config;

import java.util.ArrayList;
import java.util.List;

/**
 * UI component configuration. Supported types are {@code none}, {@code html} and {@code desktop}.
 */
public class UiConfig {

    public String type = "none";
    public String host = "127.0.0.1";
    public int port = 8090;
    public List<UiFeatureConfig> features = new ArrayList<>();
}
