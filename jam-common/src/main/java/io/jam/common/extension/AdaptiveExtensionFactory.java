package io.jam.common.extension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Adaptive extension factory that delegates to all registered factories in order.
 */
@Adaptive
public class AdaptiveExtensionFactory implements ExtensionFactory {

    private final List<ExtensionFactory> factories;

    public AdaptiveExtensionFactory() {
        List<ExtensionFactory> list = new ArrayList<>();
        list.add(new SpiExtensionFactory());
        this.factories = Collections.unmodifiableList(list);
    }

    public AdaptiveExtensionFactory(List<ExtensionFactory> factories) {
        this.factories = List.copyOf(factories);
    }

    @Override
    public <T> T getExtension(Class<T> type, String name) {
        for (ExtensionFactory factory : factories) {
            T extension = factory.getExtension(type, name);
            if (extension != null) {
                return extension;
            }
        }
        return null;
    }
}
