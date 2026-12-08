package io.jam.proxy;

import io.jam.common.extension.SPI;
import io.jam.protocol.Invoker;

/**
 * Creates typed proxies backed by an invoker.
 */
@SPI("jdk")
public interface ProxyFactory {

    <T> T getProxy(Invoker<T> invoker);
}
