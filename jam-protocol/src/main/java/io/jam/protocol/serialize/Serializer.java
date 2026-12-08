package io.jam.protocol.serialize;

import io.jam.common.extension.SPI;

/**
 * Serialization extension point.
 */
@SPI("json")
public interface Serializer {

    String serialize(Object value);

    <T> T deserialize(String data, Class<T> type);

    byte[] serializeBytes(Object value);

    <T> T deserializeBytes(byte[] data, Class<T> type);
}
