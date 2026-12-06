package ar.edu.utn.frc.tup.p4.dtos.course;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Wire contract tests for {@link CourseCohortItemResponseDto} (US-7382 T01).
 * Verifies snake_case contract with camelCase tolerated and unknown properties ignored.
 */
class CourseCohortItemResponseDtoTest {

    private static final JsonMapper DEFAULT_MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final JsonMapper SNAKE_MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    static Stream<Arguments> mappers() {
        return Stream.of(
                arguments(named("default naming", DEFAULT_MAPPER)),
                arguments(named("SNAKE_CASE naming", SNAKE_MAPPER)));
    }

    static Stream<Arguments> mappersAndStyles() {
        return mappers().flatMap(mapper -> Stream.of(true, false).map(snake ->
                arguments(mapper.get()[0], snake)));
    }

    private static String reply(boolean snake) {
        if (snake) {
            return "{"
                    + "\"id\":\"cohort-10\","
                    + "\"course_base_name\":\"Backend Pro\","
                    + "\"status\":\"ACTIVE\","
                    + "\"start_date\":\"2026-04-01\","
                    + "\"end_date\":\"2026-12-01\","
                    + "\"professor_role\":\"PROFESSOR\","
                    + "\"invitation_code\":\"INV-123\","
                    + "\"settings\":{\"color\":\"blue\"}"
                    + "}";
        } else {
            return "{"
                    + "\"id\":\"cohort-10\","
                    + "\"courseBaseName\":\"Backend Pro\","
                    + "\"status\":\"ACTIVE\","
                    + "\"startDate\":\"2026-04-01\","
                    + "\"endDate\":\"2026-12-01\","
                    + "\"professorRole\":\"PROFESSOR\","
                    + "\"invitationCode\":\"INV-123\","
                    + "\"settings\":{\"color\":\"blue\"}"
                    + "}";
        }
    }

    @ParameterizedTest(name = "[{index}] snake={1}")
    @MethodSource("mappersAndStyles")
    @DisplayName("Snake_case and camelCase payloads yield identical fields, unknown properties like settings are ignored")
    void parse_snakeOrCamelPayload_yieldsSameFields(JsonMapper mapper, boolean snake) {
        CourseCohortItemResponseDto dto = mapper.readValue(reply(snake), CourseCohortItemResponseDto.class);

        assertThat(dto.id()).isEqualTo("cohort-10");
        assertThat(dto.courseBaseName()).isEqualTo("Backend Pro");
        assertThat(dto.status()).isEqualTo("ACTIVE");
        assertThat(dto.startDate()).isEqualTo("2026-04-01");
        assertThat(dto.endDate()).isEqualTo("2026-12-01");
        assertThat(dto.professorRole()).isEqualTo("PROFESSOR");
        assertThat(dto.invitationCode()).isEqualTo("INV-123");
    }

    @ParameterizedTest
    @MethodSource("mappers")
    @DisplayName("An empty reply leaves every field null")
    void parse_emptyObject_leavesEveryFieldNull(JsonMapper mapper) {
        CourseCohortItemResponseDto dto = mapper.readValue("{}", CourseCohortItemResponseDto.class);

        assertThat(dto).isEqualTo(new CourseCohortItemResponseDto(null, null, null, null, null, null, null));
    }
}
