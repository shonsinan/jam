package io.jam.common.extension;

/**
 * Resolves extensions through the framework SPI mechanism.
 */
public class SpiExtensionFactory implements ExtensionFactory {

    @Override
    public <T> T getExtension(Class<T> type, String name) {
        ExtensionLoader<T> loader = ExtensionLoader.getExtensionLoader(type);
        if (name == null || name.isEmpty()) {
            return loader.getDefaultExtension();
        }
        return loader.getExtension(name);
    }
}
