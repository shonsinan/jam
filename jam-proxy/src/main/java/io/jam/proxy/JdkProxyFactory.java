package io.jam.proxy;

import io.jam.protocol.Invoker;

import java.lang.reflect.Proxy;

/**
 * JDK dynamic proxy factory.
 */
public class JdkProxyFactory implements ProxyFactory {

    @Override
    @SuppressWarnings("unchecked")
    public <T> T getProxy(Invoker<T> invoker) {
        Class<T> type = invoker.getInterface();
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[]{type},
                new InvokerInvocationHandler(invoker));
    }
}
