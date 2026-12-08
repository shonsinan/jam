package io.jam.ui.html;

import io.jam.ui.UiContext;
import io.jam.ui.UiOptions;
import io.jam.ui.UiProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * HTML UI provider backed by the JDK HTTP server. Serves a single page application and a small JSON
 * management API.
 */
public class HtmlUiProvider implements UiProvider {

    private static final Logger LOG = LoggerFactory.getLogger(HtmlUiProvider.class);

    private UiHttpServer server;

    @Override
    public String name() {
        return "html";
    }

    @Override
    public void start(UiContext context, UiOptions options) {
        if (server != null) {
            return;
        }
        try {
            server = new UiHttpServer(context, options.host(), options.port());
            server.start();
            LOG.info("HTML UI started at http://{}:{}/", options.host(), server.port());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to start HTML UI on " + options.host() + ":"
                    + options.port(), e);
        }
    }

    @Override
    public void stop() {
        if (server != null) {
            server.stop();
            server = null;
        }
    }

    public int port() {
        return server == null ? -1 : server.port();
    }
}
