package io.jam.proxy.builtin;

import io.jam.common.extension.Activate;
import io.jam.common.extension.ExtensionLoader;
import io.jam.monitor.audit.AuditEvent;
import io.jam.monitor.audit.AuditSink;
import io.jam.proxy.Interceptor;
import io.jam.protocol.Invocation;
import io.jam.protocol.Invoker;
import io.jam.protocol.Result;

/**
 * Writes an audit record for every invocation passing through the proxy chain.
 */
@Activate(group = "provider", order = 10)
public class AuditInterceptor implements Interceptor {

    @Override
    public Result intercept(Invoker<?> invoker, Invocation invocation) {
        long start = System.currentTimeMillis();
        Result result;
        try {
            result = invoker.invoke(invocation);
        } catch (RuntimeException e) {
            sink(AuditEvent.allow(null, action(invocation), null, "args",
                    invocation.getAttachment("sessionId"), System.currentTimeMillis() - start));
            throw e;
        }
        sink(AuditEvent.allow(null, action(invocation), null, "args",
                invocation.getAttachment("sessionId"), System.currentTimeMillis() - start));
        return result;
    }

    private String action(Invocation invocation) {
        return invocation.getServiceKey() + "#" + invocation.getMethodName();
    }

    private void sink(AuditEvent event) {
        try {
            AuditSink auditSink = ExtensionLoader.getExtensionLoader(AuditSink.class).getDefaultExtension();
            auditSink.sink(event);
        } catch (RuntimeException ignored) {
            // auditing must never break the business call
        }
    }
}
