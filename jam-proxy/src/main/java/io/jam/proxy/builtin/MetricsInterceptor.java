package io.jam.proxy.builtin;

import io.jam.common.extension.Activate;
import io.jam.common.extension.ExtensionLoader;
import io.jam.monitor.metrics.MetricsCollector;
import io.jam.proxy.Interceptor;
import io.jam.protocol.Invocation;
import io.jam.protocol.Invoker;
import io.jam.protocol.Result;

/**
 * Records invocation counts and latency.
 */
@Activate(group = "provider", order = 20)
public class MetricsInterceptor implements Interceptor {

    @Override
    public Result intercept(Invoker<?> invoker, Invocation invocation) {
        long start = System.currentTimeMillis();
        try {
            return invoker.invoke(invocation);
        } finally {
            try {
                MetricsCollector collector =
                        ExtensionLoader.getExtensionLoader(MetricsCollector.class).getDefaultExtension();
                collector.increment("jam.invoke." + invocation.getServiceKey());
                collector.record("jam.invoke.cost", System.currentTimeMillis() - start);
            } catch (RuntimeException ignored) {
                // metrics must never break the business call
            }
        }
    }
}
