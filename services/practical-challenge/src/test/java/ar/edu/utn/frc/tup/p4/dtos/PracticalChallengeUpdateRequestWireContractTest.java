package ar.edu.utn.frc.tup.p4.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the snake_case client base of the repository-backed statement edit.
 */
class PracticalChallengeUpdateRequestWireContractTest {

    private final ObjectMapper mapper = new ObjectMapper();

    private static String wireName(String fieldName) throws Exception {
        Field field = PracticalChallengeUpdateRequest.class.getDeclaredField(fieldName);
        return field.getAnnotation(JsonProperty.class).value();
    }

    @Test
    void theExpectedMainShaAndStatementAreSnakeCaseOnTheWire() throws Exception {
        String json = mapper.writeValueAsString(new PracticalChallengeUpdateRequest("Edited", "a".repeat(40)));

        assertThat(json).contains("\"expected_main_sha\"").contains("\"statement\"");
        assertThat(json).doesNotContain("expectedMainSha");
        assertThat(wireName("statement")).isEqualTo("statement");
        assertThat(wireName("expectedMainSha")).isEqualTo("expected_main_sha");
    }
}
