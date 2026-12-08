package io.jam.protocol;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A single invocation against a component or remote agent.
 */
public final class Invocation {

    private final String serviceKey;
    private final String methodName;
    private final Class<?>[] parameterTypes;
    private final Object[] arguments;
    private final Map<String, String> attachments;

    public Invocation(String serviceKey, String methodName, Class<?>[] parameterTypes,
                      Object[] arguments, Map<String, String> attachments) {
        this.serviceKey = serviceKey;
        this.methodName = methodName;
        this.parameterTypes = parameterTypes == null ? new Class<?>[0] : parameterTypes;
        this.arguments = arguments == null ? new Object[0] : arguments;
        this.attachments = attachments == null
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(attachments));
    }

    public String getServiceKey() {
        return serviceKey;
    }

    public String getMethodName() {
        return methodName;
    }

    public Class<?>[] getParameterTypes() {
        return parameterTypes;
    }

    public Object[] getArguments() {
        return arguments;
    }

    public Map<String, String> getAttachments() {
        return attachments;
    }

    public String getAttachment(String key) {
        return attachments.get(key);
    }

    @Override
    public String toString() {
        return serviceKey + "#" + methodName;
    }
}
