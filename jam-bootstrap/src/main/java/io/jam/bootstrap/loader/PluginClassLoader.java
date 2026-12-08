package io.jam.bootstrap.loader;

import java.net.URL;
import java.net.URLClassLoader;

/**
 * Class loader for external plugin jars. Kernel contracts are parent-first so a single copy of
 * every SPI interface is shared with plugins; plugin-owned packages are child-first.
 */
public class PluginClassLoader extends URLClassLoader {

    private static final String[] PARENT_FIRST_PREFIXES = {
            "java.",
            "javax.",
            "jakarta.",
            "sun.",
            "io.jam.common.",
            "io.jam.protocol.",
            "io.jam.capability.api.",
            "io.jam.monitor."
    };

    public PluginClassLoader(URL[] urls, ClassLoader parent) {
        super(urls, parent);
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> loaded = findLoadedClass(name);
            if (loaded != null) {
                return loaded;
            }
            if (isParentFirst(name)) {
                return super.loadClass(name, resolve);
            }
            try {
                Class<?> clazz = findClass(name);
                if (resolve) {
                    resolveClass(clazz);
                }
                return clazz;
            } catch (ClassNotFoundException e) {
                return super.loadClass(name, resolve);
            }
        }
    }

    private boolean isParentFirst(String name) {
        for (String prefix : PARENT_FIRST_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }
}
