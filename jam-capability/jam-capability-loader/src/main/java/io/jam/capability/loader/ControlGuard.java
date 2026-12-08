package io.jam.capability.loader;

import io.jam.capability.api.AgentControl;
import io.jam.capability.api.CapabilityAccessDeniedException;
import io.jam.capability.api.CapabilityManifest;
import io.jam.capability.api.PermissionArg;
import io.jam.capability.api.RequiresPermission;
import io.jam.monitor.audit.AuditSink;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.lang.reflect.Proxy;

/**
 * Wraps {@link AgentControl} with permission enforcement and audit. Denied calls fail closed.
 */
public class ControlGuard {

    private final CapabilityAuditHandler audit;

    public ControlGuard(AuditSink auditSink) {
        this.audit = new CapabilityAuditHandler(auditSink);
    }

    public AgentControl guard(AgentControl delegate, CapabilityManifest manifest) {
        return (AgentControl) Proxy.newProxyInstance(
                AgentControl.class.getClassLoader(),
                new Class<?>[]{AgentControl.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return method.invoke(delegate, args);
                    }
                    RequiresPermission required = method.getAnnotation(RequiresPermission.class);
                    if (required == null) {
                        return invoke(delegate, method, args);
                    }
                    String permission = resolvePermission(required.value(), method, args);
                    String action = method.getName();
                    String target = describe(args);
                    long start = System.currentTimeMillis();
                    if (!manifest.allows(permission)) {
                        String error = "Capability '" + manifest.id
                                + "' is not granted permission '" + permission + "'";
                        audit.deny(manifest.id, action, permission, target, null, error);
                        throw new CapabilityAccessDeniedException(error);
                    }
                    try {
                        Object value = invoke(delegate, method, args);
                        audit.allow(manifest.id, action, permission, target, null,
                                System.currentTimeMillis() - start);
                        return value;
                    } catch (Throwable throwable) {
                        audit.failure(manifest.id, action, permission, target, null,
                                System.currentTimeMillis() - start, throwable.getMessage());
                        throw throwable;
                    }
                });
    }

    private String resolvePermission(String base, Method method, Object[] args) {
        int index = permissionIndex(method);
        if (index >= 0 && args != null && index < args.length && args[index] != null) {
            String suffix = String.valueOf(args[index]);
            if (!suffix.isEmpty()) {
                return base + ":" + suffix;
            }
        }
        return base;
    }

    private int permissionIndex(Method method) {
        Parameter[] parameters = method.getParameters();
        for (int i = 0; i < parameters.length; i++) {
            PermissionArg arg = parameters[i].getAnnotation(PermissionArg.class);
            if (arg != null) {
                return arg.value();
            }
        }
        return -1;
    }

    private Object invoke(AgentControl delegate, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(delegate, args);
        } catch (InvocationTargetException e) {
            throw e.getTargetException();
        }
    }

    private String describe(Object[] args) {
        if (args == null || args.length == 0) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            if (builder.length() > 0) {
                builder.append(',');
            }
            builder.append(arg);
            if (builder.length() > 120) {
                return builder.substring(0, 120);
            }
        }
        return builder.toString();
    }
}
