package io.jam.common.url;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Unified configuration bus passed through the invocation chain, modelled after Dubbo's URL.
 */
public final class JamURL implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private final String protocol;
    private final String host;
    private final int port;
    private final String path;
    private final Map<String, String> parameters;

    public JamURL(String protocol, String host, int port, String path, Map<String, String> parameters) {
        this.protocol = protocol == null ? "" : protocol;
        this.host = host == null ? "" : host;
        this.port = port;
        this.path = path == null ? "" : path;
        this.parameters = parameters == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(parameters));
    }

    public JamURL(String protocol, String host, int port, String path) {
        this(protocol, host, port, path, Collections.emptyMap());
    }

    public static JamURL valueOf(String url) {
        if (url == null || url.isEmpty()) {
            return new JamURL("", "", 0, "");
        }
        String rest = url;
        String protocol = "";
        int protocolIndex = rest.indexOf("://");
        if (protocolIndex > 0) {
            protocol = rest.substring(0, protocolIndex);
            rest = rest.substring(protocolIndex + 3);
        }
        String query = "";
        int queryIndex = rest.indexOf('?');
        if (queryIndex >= 0) {
            query = rest.substring(queryIndex + 1);
            rest = rest.substring(0, queryIndex);
        }
        String path = "";
        int slash = rest.indexOf('/');
        String authority = rest;
        if (slash >= 0) {
            authority = rest.substring(0, slash);
            path = rest.substring(slash);
        }
        String host = authority;
        int port = 0;
        int colon = authority.lastIndexOf(':');
        if (colon > 0) {
            host = authority.substring(0, colon);
            try {
                port = Integer.parseInt(authority.substring(colon + 1));
            } catch (NumberFormatException ignored) {
                port = 0;
                host = authority;
            }
        }
        Map<String, String> params = new LinkedHashMap<>();
        if (!query.isEmpty()) {
            for (String pair : query.split("&")) {
                if (pair.isEmpty()) {
                    continue;
                }
                int eq = pair.indexOf('=');
                if (eq > 0) {
                    params.put(pair.substring(0, eq), pair.substring(eq + 1));
                } else {
                    params.put(pair, "");
                }
            }
        }
        return new JamURL(protocol, host, port, path, params);
    }

    public String getProtocol() {
        return protocol;
    }

    public String getHost() {
        return host;
    }

    public int getPort() {
        return port;
    }

    public String getPath() {
        return path;
    }

    public Map<String, String> getParameters() {
        return parameters;
    }

    public String getParameter(String key) {
        return parameters.get(key);
    }

    public String getParameter(String key, String defaultValue) {
        String value = parameters.get(key);
        return value == null || value.isEmpty() ? defaultValue : value;
    }

    public int getParameter(String key, int defaultValue) {
        String value = parameters.get(key);
        if (value == null || value.isEmpty()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public JamURL addParameter(String key, String value) {
        if (key == null || value == null) {
            return this;
        }
        Map<String, String> copy = new LinkedHashMap<>(parameters);
        copy.put(key, value);
        return new JamURL(protocol, host, port, path, copy);
    }

    public JamURL addParameters(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return this;
        }
        Map<String, String> copy = new LinkedHashMap<>(parameters);
        copy.putAll(params);
        return new JamURL(protocol, host, port, path, copy);
    }

    public String toServiceKey() {
        return protocol + "://" + host + ":" + port + path;
    }

    @Override
    public String toString() {
        StringBuilder builder = new StringBuilder(toServiceKey());
        if (!parameters.isEmpty()) {
            builder.append('?');
            boolean first = true;
            for (Map.Entry<String, String> entry : parameters.entrySet()) {
                if (!first) {
                    builder.append('&');
                }
                builder.append(entry.getKey()).append('=').append(entry.getValue());
                first = false;
            }
        }
        return builder.toString();
    }
}
