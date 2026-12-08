package io.jam.common.extension;

/**
 * Supplies extension instances for dependency injection into other extensions.
 */
@SPI("spi")
public interface ExtensionFactory {

    /**
     * Returns an extension instance. When {@code name} is {@code null} or empty the default
     * extension of {@code type} is returned.
     */
    <T> T getExtension(Class<T> type, String name);
}
