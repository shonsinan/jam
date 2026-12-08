package io.jam.registry;

/**
 * Metadata about an extension discovered by the extension loader.
 */
public record ExtensionMeta(String name, Class<?> extensionType, String extensionClass) {
}
