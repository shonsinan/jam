package io.jam.protocol;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Invocation result carrying either a value or an error.
 */
public final class Result {

    private final Object value;
    private final Throwable error;
    private final Map<String, String> attachments;

    private Result(Object value, Throwable error, Map<String, String> attachments) {
        this.value = value;
        this.error = error;
        this.attachments = attachments == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attachments));
    }

    public static Result ok(Object value) {
        return new Result(value, null, Collections.emptyMap());
    }

    public static Result ok(Object value, Map<String, String> attachments) {
        return new Result(value, null, attachments);
    }

    public static Result fail(Throwable error) {
        return new Result(null, error, Collections.emptyMap());
    }

    public boolean hasError() {
        return error != null;
    }

    public Object getValue() {
        return value;
    }

    public Throwable getError() {
        return error;
    }

    public Map<String, String> getAttachments() {
        return attachments;
    }
}
