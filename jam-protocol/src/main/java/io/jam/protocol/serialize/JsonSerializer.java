package io.jam.protocol.serialize;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.jam.protocol.RpcException;

/**
 * Jackson based JSON serializer used by the kernel by default.
 */
public class JsonSerializer implements Serializer {

    private final ObjectMapper mapper;

    public JsonSerializer() {
        this(new ObjectMapper().findAndRegisterModules());
    }

    public JsonSerializer(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public ObjectMapper mapper() {
        return mapper;
    }

    @Override
    public String serialize(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new RpcException("Failed to serialize " + value, e);
        }
    }

    @Override
    public <T> T deserialize(String data, Class<T> type) {
        try {
            return mapper.readValue(data, type);
        } catch (Exception e) {
            throw new RpcException("Failed to deserialize to " + type.getName(), e);
        }
    }

    @Override
    public byte[] serializeBytes(Object value) {
        try {
            return mapper.writeValueAsBytes(value);
        } catch (Exception e) {
            throw new RpcException("Failed to serialize " + value, e);
        }
    }

    @Override
    public <T> T deserializeBytes(byte[] data, Class<T> type) {
        try {
            return mapper.readValue(data, type);
        } catch (Exception e) {
            throw new RpcException("Failed to deserialize to " + type.getName(), e);
        }
    }
}
