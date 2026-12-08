package io.jam.proxy;

import io.jam.protocol.Invocation;
import io.jam.protocol.Invoker;
import io.jam.protocol.Result;
import io.jam.protocol.RpcException;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.Collections;

/**
 * Adapts a method call to a protocol invocation.
 */
public final class InvokerInvocationHandler implements InvocationHandler {

    private final Invoker<?> invoker;

    public InvokerInvocationHandler(Invoker<?> invoker) {
        this.invoker = invoker;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return method.invoke(this, args);
        }
        Invocation invocation = new Invocation(
                invoker.getInterface().getName(),
                method.getName(),
                method.getParameterTypes(),
                args,
                Collections.emptyMap());
        Result result = invoker.invoke(invocation);
        if (result.hasError()) {
            throw new RpcException("Invocation failed: " + invocation, result.getError());
        }
        return result.getValue();
    }
}
