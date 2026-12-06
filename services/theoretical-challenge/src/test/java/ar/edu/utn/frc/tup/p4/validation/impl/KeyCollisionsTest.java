package ar.edu.utn.frc.tup.p4.validation.impl;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU48 #4825: una clave repetida en camelCase y snake_case haria validar una cosa y guardar
 * otra; se detecta en cualquier nivel del JSON.
 */
class KeyCollisionsTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @ParameterizedTest(name = "HU48: {0} choca")
    @DisplayName("HU48: dos claves que se normalizan a la misma chocan")
    @ValueSource(strings = {
        "{\"optionIds\":[\"a\"],\"option_ids\":[\"b\"]}",
        "{\"optionIds\":[\"a\"],\"option__ids\":[\"b\"]}",
        "{\"correctIndex\":0,\"correct_index\":1}",
        "{\"gaps\":[{\"correctIndex\":0,\"correct_index\":1}]}",
        "{\"scoring\":{\"mode\":\"SINGLE\",\"floor\":0,\"floor_\":-100}}"
    })
    void collidingKeysAreDetected(final String json) {
        assertThat(KeyCollisions.present(MAPPER.readTree(json))).isTrue();
    }

    @ParameterizedTest(name = "HU48: {0} no choca")
    @DisplayName("HU48: claves distintas, aunque una sea snake_case, no chocan")
    @ValueSource(strings = {
        "{\"options\":[\"a\",\"b\"],\"option_ids\":[\"a\",\"b\"]}",
        "{\"correctIndex\":0,\"scoring\":{\"mode\":\"SINGLE\"}}",
        "[{\"a\":1},{\"a\":2}]",
        "\"texto\""
    })
    void distinctKeysDoNotCollide(final String json) {
        assertThat(KeyCollisions.present(MAPPER.readTree(json))).isFalse();
    }
}
