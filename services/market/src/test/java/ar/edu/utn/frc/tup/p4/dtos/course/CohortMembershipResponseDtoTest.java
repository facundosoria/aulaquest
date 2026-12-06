package ar.edu.utn.frc.tup.p4.dtos.course;

import java.util.stream.Stream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.DisplayName;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Wire contract of the confirmed Cursos membership reply (US-7343 T01, design AD3 and AD4): the five fields are read
 * in snake_case with camelCase tolerated, any other field is ignored, unknown enum values are kept as raw text, an
 * absent flag stays {@code null}, and the result does not depend on the naming strategy of the mapper in use.
 */
class CohortMembershipResponseDtoTest {

    /**
     * Both mappers reject unknown properties so that the tests prove the DTO annotation, not a lenient default.
     */
    private static final JsonMapper DEFAULT_MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
    private static final JsonMapper SNAKE_MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    private static final String SNAKE_MEMBER = "{\"course_cohort_id\":\"cohort-1\",\"cohort_status\":\"ACTIVE\","
            + "\"role\":\"PROFESSOR\",\"can_read\":true,\"can_write\":false,\"foo\":{\"bar\":1}}";
    private static final String CAMEL_MEMBER = "{\"courseCohortId\":\"cohort-1\",\"cohortStatus\":\"ACTIVE\","
            + "\"role\":\"PROFESSOR\",\"canRead\":true,\"canWrite\":false,\"foo\":{\"bar\":1}}";

    static Stream<Arguments> mappers() {
        return Stream.of(
                arguments(named("default naming", DEFAULT_MAPPER)),
                arguments(named("SNAKE_CASE naming", SNAKE_MAPPER)));
    }

    static Stream<Arguments> mappersAndStyles() {
        return mappers().flatMap(mapper -> Stream.of(
                arguments(mapper.get()[0], named("snake_case keys", SNAKE_MEMBER)),
                arguments(mapper.get()[0], named("camelCase keys", CAMEL_MEMBER))));
    }

    @ParameterizedTest(name = "[{index}] {0}, {1}")
    @MethodSource("mappersAndStyles")
    @DisplayName("Snake_case and camelCase member replies yield the same fields and foo is ignored")
    void parse_memberInEitherKeyStyle_yieldsSameFields(JsonMapper mapper, String json) {
        CohortMembershipResponseDto dto = mapper.readValue(json, CohortMembershipResponseDto.class);

        assertThat(dto).isEqualTo(new CohortMembershipResponseDto("cohort-1", "ACTIVE", "PROFESSOR", true, false));
    }

    @ParameterizedTest
    @MethodSource("mappers")
    @DisplayName("A non-member reply has no role and both flags false")
    void parse_nonMemberReply_hasNoRoleAndFalseFlags(JsonMapper mapper) {
        CohortMembershipResponseDto dto = mapper.readValue("{\"course_cohort_id\":\"c-1\",\"cohort_status\":\"ACTIVE\","
                + "\"role\":null,\"can_read\":false,\"can_write\":false}", CohortMembershipResponseDto.class);

        assertThat(dto).isEqualTo(new CohortMembershipResponseDto("c-1", "ACTIVE", null, false, false));
    }

    @ParameterizedTest
    @MethodSource("mappers")
    @DisplayName("Unknown status and role values are kept as received instead of failing the parse")
    void parse_unknownEnumValues_areKeptRaw(JsonMapper mapper) {
        CohortMembershipResponseDto dto = mapper.readValue(
                "{\"cohort_status\":\"PAUSED\",\"role\":\"ADMIN\"}", CohortMembershipResponseDto.class);

        assertThat(dto.cohortStatus()).isEqualTo("PAUSED");
        assertThat(dto.role()).isEqualTo("ADMIN");
    }

    @ParameterizedTest
    @MethodSource("mappers")
    @DisplayName("An empty reply leaves every field null, so an absent flag is not read as false")
    void parse_emptyReply_leavesEveryFieldNull(JsonMapper mapper) {
        CohortMembershipResponseDto dto = mapper.readValue("{}", CohortMembershipResponseDto.class);

        assertThat(dto).isEqualTo(new CohortMembershipResponseDto(null, null, null, null, null));
    }
}
