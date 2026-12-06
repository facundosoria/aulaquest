package ar.edu.utn.frc.tup.p4.dtos;

import ar.edu.utn.frc.tup.p4.configs.JsonNullableToolsJacksonModule;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuthoringEnabledDeserializerTest {

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new JsonNullableToolsJacksonModule())
            .build();

    @Test
    void readsRealJsonBooleans() {
        assertThat(read("{\"authoring_enabled\":true}").getAuthoringEnabled().get()).isTrue();
        assertThat(read("{\"authoring_enabled\":false}").getAuthoringEnabled().get()).isFalse();
    }

    @Test
    void keepsNullAndAbsentAsNoChange() {
        assertThat(read("{\"authoring_enabled\":null}").getAuthoringEnabled().get()).isNull();
        assertThat(read("{}").getAuthoringEnabled().isPresent()).isFalse();
    }

    @Test
    void rejectsStringsNumbersObjectsAndArrays() {
        List<String> bodies = List.of(
                "{\"authoring_enabled\":\"true\"}",
                "{\"authoring_enabled\":1}",
                "{\"authoring_enabled\":0}",
                "{\"authoring_enabled\":1.5}",
                "{\"authoring_enabled\":{}}",
                "{\"authoring_enabled\":[]}");

        for (String body : bodies) {
            assertThatThrownBy(() -> read(body))
                    .as(body)
                    .isInstanceOf(JacksonException.class);
        }
    }

    private UpdateCourseCohortRequestDto read(String body) {
        return mapper.readValue(body, UpdateCourseCohortRequestDto.class);
    }
}
