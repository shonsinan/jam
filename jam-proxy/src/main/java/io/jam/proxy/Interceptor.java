package io.jam.proxy;

import io.jam.common.extension.SPI;
import io.jam.protocol.Invocation;
import io.jam.protocol.Invoker;
import io.jam.protocol.Result;

/**
 * Cross-cutting interceptor around invocations.
 */
@SPI
public interface Interceptor {

    Result intercept(Invoker<?> invoker, Invocation invocation);
}
