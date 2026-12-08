package io.jam.ui;

import java.util.Collections;
import java.util.List;

/**
 * Read model of a loaded component exposed to UIs.
 */
public record UiComponentInfo(
        String id,
        String name,
        String layer,
        String type,
        String implementation,
        boolean required,
        String status,
        List<String> features) {

    public UiComponentInfo {
        features = features == null ? List.of() : Collections.unmodifiableList(features);
    }
}
