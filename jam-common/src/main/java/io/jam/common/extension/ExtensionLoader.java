package io.jam.common.extension;

import io.jam.common.lifecycle.Lifecycle;
import io.jam.common.url.JamURL;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Dubbo style extension loader: named extensions, wrappers (AOP), setter injection,
 * {@link Activate} groups and runtime adaptive dispatch.
 */
public final class ExtensionLoader<T> {

    private static final Logger LOG = LoggerFactory.getLogger(ExtensionLoader.class);
    private static final String[] DIRECTORIES = {
            "META-INF/jam/internal/",
            "META-INF/jam/",
            "META-INF/services/"
    };
    private static final ExtensionFactory DEFAULT_FACTORY = new SpiExtensionFactory();
    private static final ConcurrentMap<Class<?>, ExtensionLoader<?>> LOADERS = new ConcurrentHashMap<>();

    private final Class<T> type;
    private final ClassLoader classLoader;
    private final ConcurrentMap<String, Class<?>> extensionClasses = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, T> instances = new ConcurrentHashMap<>();
    private final List<Class<T>> wrapperClasses = new ArrayList<>();
    private final Object lock = new Object();

    private volatile Class<T> cachedAdaptiveClass;
    private volatile T cachedAdaptiveInstance;
    private volatile String cachedDefaultName;
    private volatile boolean loaded;

    private ExtensionLoader(Class<T> type) {
        this.type = type;
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        this.classLoader = tccl != null ? tccl : type.getClassLoader();
    }

    @SuppressWarnings("unchecked")
    public static <T> ExtensionLoader<T> getExtensionLoader(Class<T> type) {
        if (type == null) {
            throw new IllegalArgumentException("Extension type must not be null");
        }
        if (!type.isInterface()) {
            throw new IllegalArgumentException("Extension type must be an interface: " + type.getName());
        }
        if (!type.isAnnotationPresent(SPI.class)) {
            throw new IllegalArgumentException("Extension type must be annotated with @SPI: " + type.getName());
        }
        return (ExtensionLoader<T>) LOADERS.computeIfAbsent(type, ExtensionLoader::new);
    }

    public Class<T> getExtensionClass() {
        return type;
    }

    public String getDefaultExtensionName() {
        ensureLoaded();
        return cachedDefaultName;
    }

    public Set<String> getSupportedExtensions() {
        ensureLoaded();
        return Collections.unmodifiableSet(new LinkedHashSet<>(extensionClasses.keySet()));
    }

    public T getDefaultExtension() {
        ensureLoaded();
        if (cachedDefaultName == null || !extensionClasses.containsKey(cachedDefaultName)) {
            throw new ExtensionException("No default extension found for " + type.getName()
                    + ", available: " + extensionClasses.keySet());
        }
        return getExtension(cachedDefaultName);
    }

    public T getExtension(String name) {
        if (name == null || name.isEmpty()) {
            return getDefaultExtension();
        }
        ensureLoaded();
        T instance = instances.get(name);
        if (instance != null) {
            return instance;
        }
        Class<?> clazz = extensionClasses.get(name);
        if (clazz == null) {
            throw new ExtensionException("No extension named '" + name + "' for " + type.getName()
                    + ", available: " + extensionClasses.keySet());
        }
        synchronized (lock) {
            instance = instances.get(name);
            if (instance != null) {
                return instance;
            }
            instance = createExtension(name, clazz);
            instances.put(name, instance);
            return instance;
        }
    }

    private void ensureLoaded() {
        if (loaded) {
            return;
        }
        synchronized (lock) {
            if (loaded) {
                return;
            }
            loadDirectory();
            SPI spi = type.getAnnotation(SPI.class);
            if (spi != null && !spi.value().isEmpty()) {
                cachedDefaultName = spi.value();
            }
            loaded = true;
        }
    }

    private void loadDirectory() {
        for (String directory : DIRECTORIES) {
            String fileName = directory + type.getName();
            try {
                Enumeration<URL> urls = classLoader.getResources(fileName);
                while (urls.hasMoreElements()) {
                    URL url = urls.nextElement();
                    readConfiguration(url);
                }
            } catch (Exception e) {
                throw new ExtensionException("Failed to load extension configuration: " + fileName, e);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void readConfiguration(URL url) throws Exception {
        String source = url.toString();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(url.openStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int comment = line.indexOf('#');
                if (comment >= 0) {
                    line = line.substring(0, comment);
                }
                line = line.trim();
                if (line.isEmpty()) {
                    continue;
                }
                String name;
                String className;
                int separator = line.indexOf('=');
                if (separator > 0) {
                    name = line.substring(0, separator).trim();
                    className = line.substring(separator + 1).trim();
                } else {
                    className = line;
                    name = defaultName(className);
                }
                if (name.isEmpty() || className.isEmpty()) {
                    throw new ExtensionException("Invalid extension entry in " + source + ": " + line);
                }
                loadClass(name, className, source);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void loadClass(String name, String className, String source) throws Exception {
        Class<?> raw = Class.forName(className, false, classLoader);
        if (!type.isAssignableFrom(raw)) {
            throw new ExtensionException("Extension class " + className + " does not implement " + type.getName());
        }
        Class<T> clazz = (Class<T>) raw;
        if (clazz.isAnnotationPresent(Adaptive.class)) {
            if (cachedAdaptiveClass != null && cachedAdaptiveClass != clazz) {
                throw new ExtensionException("More than one adaptive class for " + type.getName());
            }
            cachedAdaptiveClass = clazz;
            return;
        }
        if (isWrapperClass(clazz)) {
            wrapperClasses.add(clazz);
            return;
        }
        if (Modifier.isAbstract(clazz.getModifiers()) || clazz.isInterface()) {
            return;
        }
        Class<?> previous = extensionClasses.putIfAbsent(name, clazz);
        if (previous != null && previous != clazz) {
            throw new ExtensionException("Duplicate extension name '" + name + "' for " + type.getName()
                    + ": " + previous.getName() + " and " + className + " (" + source + ")");
        }
        if (cachedDefaultName == null) {
            cachedDefaultName = name;
        }
    }

    private boolean isWrapperClass(Class<T> clazz) {
        if (Modifier.isAbstract(clazz.getModifiers()) || clazz.isInterface()) {
            return false;
        }
        try {
            clazz.getConstructor(type);
        } catch (NoSuchMethodException e) {
            return false;
        }
        try {
            clazz.getConstructor();
            return false;
        } catch (NoSuchMethodException e) {
            return true;
        }
    }

    @SuppressWarnings("unchecked")
    private T createExtension(String name, Class<?> clazz) {
        T instance = instantiate((Class<T>) clazz);
        injectExtension(instance);
        for (Class<T> wrapperClass : wrapperClasses) {
            try {
                Constructor<T> constructor = wrapperClass.getConstructor(type);
                T wrapped = constructor.newInstance(instance);
                injectExtension(wrapped);
                instance = wrapped;
            } catch (Exception e) {
                throw new ExtensionException("Failed to create wrapper " + wrapperClass.getName()
                        + " for extension " + name, e);
            }
        }
        LOG.debug("Created extension {}={} for {}", name, clazz.getName(), type.getName());
        return instance;
    }

    private T instantiate(Class<T> clazz) {
        try {
            Constructor<T> constructor = clazz.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (Exception e) {
            throw new ExtensionException("Failed to instantiate extension " + clazz.getName(), e);
        }
    }

    private void injectExtension(T instance) {
        for (Method method : instance.getClass().getMethods()) {
            if (!method.getName().startsWith("set") || method.getParameterCount() != 1) {
                continue;
            }
            Class<?> parameterType = method.getParameterTypes()[0];
            if (!parameterType.isInterface() || !parameterType.isAnnotationPresent(SPI.class)) {
                continue;
            }
            try {
                Object extension = DEFAULT_FACTORY.getExtension(parameterType, null);
                if (extension != null) {
                    method.invoke(instance, extension);
                }
            } catch (Exception e) {
                throw new ExtensionException("Failed to inject " + parameterType.getName()
                        + " into " + instance.getClass().getName(), e);
            }
        }
    }

    public List<T> getActivateExtensions(String group) {
        ensureLoaded();
        List<Class<?>> candidates = new ArrayList<>();
        for (Class<?> clazz : extensionClasses.values()) {
            if (!clazz.isAnnotationPresent(Activate.class)) {
                continue;
            }
            Activate activate = clazz.getAnnotation(Activate.class);
            if (!matchesGroup(activate, group)) {
                continue;
            }
            if (!candidates.contains(clazz)) {
                candidates.add(clazz);
            }
        }
        candidates.sort((a, b) -> Integer.compare(
                a.getAnnotation(Activate.class).order(),
                b.getAnnotation(Activate.class).order()));
        List<T> result = new ArrayList<>();
        for (Class<?> clazz : candidates) {
            for (Map.Entry<String, Class<?>> entry : extensionClasses.entrySet()) {
                if (entry.getValue() == clazz) {
                    result.add(getExtension(entry.getKey()));
                    break;
                }
            }
        }
        return result;
    }

    private boolean matchesGroup(Activate activate, String group) {
        String[] groups = activate.group();
        if (groups.length == 0) {
            return true;
        }
        if (group == null) {
            return false;
        }
        for (String candidate : groups) {
            if (candidate.equals(group)) {
                return true;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    public T getAdaptiveExtension() {
        T instance = cachedAdaptiveInstance;
        if (instance != null) {
            return instance;
        }
        ensureLoaded();
        synchronized (lock) {
            if (cachedAdaptiveInstance != null) {
                return cachedAdaptiveInstance;
            }
            if (cachedAdaptiveClass != null) {
                cachedAdaptiveInstance = instantiate(cachedAdaptiveClass);
                injectExtension(cachedAdaptiveInstance);
            } else {
                cachedAdaptiveInstance = (T) Proxy.newProxyInstance(
                        classLoader, new Class<?>[]{type}, new AdaptiveInvocationHandler());
            }
            return cachedAdaptiveInstance;
        }
    }

    public void destroy() {
        synchronized (lock) {
            for (T instance : instances.values()) {
                if (instance instanceof Lifecycle) {
                    try {
                        ((Lifecycle) instance).destroy();
                    } catch (Exception e) {
                        LOG.warn("Failed to destroy extension {}", instance.getClass().getName(), e);
                    }
                }
            }
            instances.clear();
            extensionClasses.clear();
            wrapperClasses.clear();
            cachedAdaptiveClass = null;
            cachedAdaptiveInstance = null;
            cachedDefaultName = null;
            loaded = false;
        }
        LOADERS.remove(type);
    }

    private String defaultName(String className) {
        String simpleName = className.substring(className.lastIndexOf('.') + 1);
        int dollar = simpleName.lastIndexOf('$');
        if (dollar >= 0) {
            simpleName = simpleName.substring(dollar + 1);
        }
        if (simpleName.isEmpty()) {
            return simpleName;
        }
        return Character.toLowerCase(simpleName.charAt(0)) + simpleName.substring(1);
    }

    private final class AdaptiveInvocationHandler implements InvocationHandler {

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if (method.getDeclaringClass() == Object.class) {
                return method.invoke(this, args);
            }
            Adaptive adaptive = method.getAnnotation(Adaptive.class);
            if (adaptive == null) {
                throw new ExtensionException("Method " + method.getName()
                        + " of " + type.getName() + " is not adaptive");
            }
            JamURL url = findUrl(method, args);
            if (url == null) {
                throw new ExtensionException("Adaptive method " + method.getName()
                        + " requires a JamURL parameter");
            }
            String key = adaptive.value().length > 0
                    ? adaptive.value()[0]
                    : type.getSimpleName().toLowerCase();
            String name = url.getParameter(key, cachedDefaultName);
            if (name == null || name.isEmpty()) {
                throw new ExtensionException("No adaptive extension name for key '" + key + "'");
            }
            T extension = getExtension(name);
            try {
                return method.invoke(extension, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                throw e.getTargetException();
            }
        }

        private JamURL findUrl(Method method, Object[] args) {
            if (args == null) {
                return null;
            }
            Parameter[] parameters = method.getParameters();
            for (int i = 0; i < parameters.length; i++) {
                if (parameters[i].isAnnotationPresent(AdaptiveUrl.class)
                        && args[i] instanceof JamURL) {
                    return (JamURL) args[i];
                }
            }
            for (Object arg : args) {
                if (arg instanceof JamURL) {
                    return (JamURL) arg;
                }
            }
            return null;
        }
    }

    @Override
    public String toString() {
        return "ExtensionLoader{" + type.getName() + "}";
    }

    /**
     * Diagnostics helper that exposes loaded extension classes.
     */
    public Map<String, Class<?>> getExtensionClasses() {
        ensureLoaded();
        Map<String, Class<?>> copy = new LinkedHashMap<>();
        extensionClasses.forEach((name, clazz) -> copy.put(Objects.requireNonNull(name), clazz));
        return Collections.unmodifiableMap(copy);
    }
}
