package com.utn.socialnotifications.chat.message;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/** Message text must arrive as a JSON string, never coerced from a number or an object. */
class StrictTextDeserializerTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new SimpleModule().addDeserializer(String.class, new StrictTextDeserializer()))
            .build();

    @Test
    void readsAString() {
        assertThat(mapper.readValue("\"hola\"", String.class)).isEqualTo("hola");
    }

    @Test
    void refusesAnythingElse() {
        assertThrows(DatabindException.class, () -> mapper.readValue("12", String.class));
        assertThrows(DatabindException.class, () -> mapper.readValue("{\"a\":1}", String.class));
    }
}
