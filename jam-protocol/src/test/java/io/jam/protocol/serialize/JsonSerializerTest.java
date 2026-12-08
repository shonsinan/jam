package io.jam.protocol.serialize;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JsonSerializerTest {

    record Payload(String name, int count) {
    }

    @Test
    void roundTripsJson() {
        JsonSerializer serializer = new JsonSerializer();
        String json = serializer.serialize(new Payload("jam", 2));
        Payload payload = serializer.deserialize(json, Payload.class);
        assertEquals("jam", payload.name());
        assertEquals(2, payload.count());
    }
}
