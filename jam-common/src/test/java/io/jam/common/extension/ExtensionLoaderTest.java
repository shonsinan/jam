package io.jam.common.extension;

import io.jam.common.url.JamURL;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExtensionLoaderTest {

    @SPI("hello")
    public interface TestSpi {

        String name();

        @Adaptive("testspi")
        String whoAmI(@AdaptiveUrl JamURL url);
    }

    @Activate(group = "test", order = 1)
    public static class HelloExtension implements TestSpi {

        @Override
        public String name() {
            return "hello";
        }

        @Override
        public String whoAmI(JamURL url) {
            return "hello:" + url.getParameter("testspi");
        }
    }

    public static class WrapperExtension implements TestSpi {

        private final TestSpi delegate;

        public WrapperExtension(TestSpi delegate) {
            this.delegate = delegate;
        }

        @Override
        public String name() {
            return "[" + delegate.name() + "]";
        }

        @Override
        public String whoAmI(JamURL url) {
            return "[" + delegate.whoAmI(url) + "]";
        }
    }

    @Test
    void loadsNamedAndDefaultExtensionWithWrapper() {
        ExtensionLoader<TestSpi> loader = ExtensionLoader.getExtensionLoader(TestSpi.class);
        assertTrue(loader.getSupportedExtensions().contains("hello"));
        assertEquals("hello", loader.getDefaultExtensionName());

        TestSpi extension = loader.getExtension("hello");
        assertNotNull(extension);
        assertTrue(extension instanceof WrapperExtension, "wrapper must be applied");
        assertEquals("[hello]", extension.name());
        assertTrue(loader.getExtension("hello") == extension, "extension instance must be cached");
    }

    @Test
    void activatesExtensionByGroup() {
        ExtensionLoader<TestSpi> loader = ExtensionLoader.getExtensionLoader(TestSpi.class);
        List<TestSpi> activated = loader.getActivateExtensions("test");
        assertFalse(activated.isEmpty());
        assertTrue(activated.stream().anyMatch(e -> "[hello]".equals(e.name())));
        assertTrue(loader.getActivateExtensions("other").isEmpty());
    }

    @Test
    void adaptiveDispatchUsesUrlParameter() {
        ExtensionLoader<TestSpi> loader = ExtensionLoader.getExtensionLoader(TestSpi.class);
        TestSpi adaptive = loader.getAdaptiveExtension();
        assertEquals("[hello:hello]", adaptive.whoAmI(JamURL.valueOf("jam://local?testspi=hello")));
    }
}
