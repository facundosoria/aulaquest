package ar.edu.utn.frc.tup.p4.dtos.library;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * H-40 - {@code version} es alias de {@code expected_version}; si llegan los dos, gana {@code expected_version}.
 */
class SavedCriterionRequestTest {

    private static final String BODY = "\"key\":\"concepto\",\"name\":\"Concepto\",\"description\":\"Explica una pila\"";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("H-40: sin version esperada, el campo queda vacio")
    void withoutAnyVersionTheExpectedVersionIsNull() {
        assertThat(read("{" + BODY + "}").expectedVersion()).isNull();
    }

    @Test
    @DisplayName("H-40: expected_version se lee como antes")
    void expectedVersionIsRead() {
        assertThat(read("{" + BODY + ",\"expected_version\":2}").expectedVersion()).isEqualTo(2);
    }

    @Test
    @DisplayName("H-40: el alias version se toma como version esperada")
    void theAliasVersionIsRead() {
        assertThat(read("{" + BODY + ",\"version\":3}").expectedVersion()).isEqualTo(3);
    }

    @Test
    @DisplayName("H-40: si llegan expected_version y version, gana expected_version, sin importar el orden del JSON")
    void expectedVersionWinsOverTheAlias() {
        assertThat(read("{" + BODY + ",\"expected_version\":2,\"version\":5}").expectedVersion()).isEqualTo(2);
        assertThat(read("{" + BODY + ",\"version\":5,\"expected_version\":2}").expectedVersion()).isEqualTo(2);
    }

    private SavedCriterionRequest read(final String json) {
        return mapper.readValue(json, SavedCriterionRequest.class);
    }
}
