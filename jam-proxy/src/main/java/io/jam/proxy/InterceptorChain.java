package io.jam.proxy;

import io.jam.protocol.Invocation;
import io.jam.protocol.Invoker;
import io.jam.protocol.Result;

import java.util.List;

/**
 * Ordered interceptor chain.
 */
public final class InterceptorChain {

    private final List<Interceptor> interceptors;

    public InterceptorChain(List<Interceptor> interceptors) {
        this.interceptors = interceptors == null ? List.of() : List.copyOf(interceptors);
    }

    public Result invoke(Invoker<?> invoker, Invocation invocation) {
        Invoker<?> current = invoker;
        for (int i = interceptors.size() - 1; i >= 0; i--) {
            current = new InterceptorInvoker(current, interceptors.get(i));
        }
        return current.invoke(invocation);
    }

    private static final class InterceptorInvoker implements Invoker<Object> {

        private final Invoker<?> delegate;
        private final Interceptor interceptor;

        private InterceptorInvoker(Invoker<?> delegate, Interceptor interceptor) {
            this.delegate = delegate;
            this.interceptor = interceptor;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Class<Object> getInterface() {
            return (Class<Object>) delegate.getInterface();
        }

        @Override
        public Result invoke(Invocation invocation) {
            return interceptor.intercept(delegate, invocation);
        }
    }
}
