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
 * Wire contract tests for {@link StudentCohortEnrollmentResponseDto} (US-7382 T01).
 * Verifies snake_case contract with camelCase tolerated and unknown properties ignored.
 */
class StudentCohortEnrollmentResponseDtoTest {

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
                    + "\"enrollment_id\":\"en-1\","
                    + "\"cohort_id\":\"c-1\","
                    + "\"course_base_name\":\"Course 101\","
                    + "\"course_base_description\":\"Intro\","
                    + "\"cohort_status\":\"ACTIVE\","
                    + "\"start_date\":\"2026-03-01\","
                    + "\"end_date\":\"2026-11-30\","
                    + "\"enrollment_status\":\"VALIDATED\","
                    + "\"enrolled_datetime\":\"2026-03-02T10:00:00Z\","
                    + "\"unknown_extra\":\"ignored\""
                    + "}";
        } else {
            return "{"
                    + "\"enrollmentId\":\"en-1\","
                    + "\"cohortId\":\"c-1\","
                    + "\"courseBaseName\":\"Course 101\","
                    + "\"courseBaseDescription\":\"Intro\","
                    + "\"cohortStatus\":\"ACTIVE\","
                    + "\"startDate\":\"2026-03-01\","
                    + "\"endDate\":\"2026-11-30\","
                    + "\"enrollmentStatus\":\"VALIDATED\","
                    + "\"enrolledDatetime\":\"2026-03-02T10:00:00Z\","
                    + "\"unknown_extra\":\"ignored\""
                    + "}";
        }
    }

    @ParameterizedTest(name = "[{index}] snake={1}")
    @MethodSource("mappersAndStyles")
    @DisplayName("Snake_case and camelCase payloads yield identical fields, unknown properties are ignored")
    void parse_snakeOrCamelPayload_yieldsSameFields(JsonMapper mapper, boolean snake) {
        StudentCohortEnrollmentResponseDto dto = mapper.readValue(reply(snake), StudentCohortEnrollmentResponseDto.class);

        assertThat(dto.enrollmentId()).isEqualTo("en-1");
        assertThat(dto.cohortId()).isEqualTo("c-1");
        assertThat(dto.courseBaseName()).isEqualTo("Course 101");
        assertThat(dto.courseBaseDescription()).isEqualTo("Intro");
        assertThat(dto.cohortStatus()).isEqualTo("ACTIVE");
        assertThat(dto.startDate()).isEqualTo("2026-03-01");
        assertThat(dto.endDate()).isEqualTo("2026-11-30");
        assertThat(dto.enrollmentStatus()).isEqualTo("VALIDATED");
        assertThat(dto.enrolledDatetime()).isEqualTo("2026-03-02T10:00:00Z");
    }

    @ParameterizedTest
    @MethodSource("mappers")
    @DisplayName("An empty reply leaves every field null")
    void parse_emptyObject_leavesEveryFieldNull(JsonMapper mapper) {
        StudentCohortEnrollmentResponseDto dto = mapper.readValue("{}", StudentCohortEnrollmentResponseDto.class);

        assertThat(dto).isEqualTo(new StudentCohortEnrollmentResponseDto(null, null, null, null, null, null, null, null, null));
    }
}
