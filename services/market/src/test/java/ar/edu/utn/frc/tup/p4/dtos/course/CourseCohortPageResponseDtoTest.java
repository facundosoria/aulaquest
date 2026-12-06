package ar.edu.utn.frc.tup.p4.dtos.course;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Named.named;
import static org.junit.jupiter.params.provider.Arguments.arguments;

/**
 * Wire contract tests for {@link CourseCohortPageResponseDto} (US-7382 T01).
 * Verifies snake_case contract with camelCase tolerated and unknown properties ignored.
 */
class CourseCohortPageResponseDtoTest {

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
                    + "\"content\":[{\"id\":\"c-1\",\"course_base_name\":\"Math\",\"status\":\"ACTIVE\"}],"
                    + "\"page\":0,"
                    + "\"size\":10,"
                    + "\"total_elements\":25,"
                    + "\"total_pages\":3,"
                    + "\"extra\":\"ignore\""
                    + "}";
        } else {
            return "{"
                    + "\"content\":[{\"id\":\"c-1\",\"courseBaseName\":\"Math\",\"status\":\"ACTIVE\"}],"
                    + "\"page\":0,"
                    + "\"size\":10,"
                    + "\"totalElements\":25,"
                    + "\"totalPages\":3,"
                    + "\"extra\":\"ignore\""
                    + "}";
        }
    }

    @ParameterizedTest(name = "[{index}] snake={1}")
    @MethodSource("mappersAndStyles")
    @DisplayName("Snake_case and camelCase payloads yield identical page fields, unknown properties are ignored")
    void parse_snakeOrCamelPayload_yieldsSameFields(JsonMapper mapper, boolean snake) {
        CourseCohortPageResponseDto dto = mapper.readValue(reply(snake), CourseCohortPageResponseDto.class);

        assertThat(dto.content()).hasSize(1);
        assertThat(dto.content().get(0).id()).isEqualTo("c-1");
        assertThat(dto.content().get(0).courseBaseName()).isEqualTo("Math");
        assertThat(dto.page()).isZero();
        assertThat(dto.size()).isEqualTo(10);
        assertThat(dto.totalElements()).isEqualTo(25L);
        assertThat(dto.totalPages()).isEqualTo(3);
    }

    @ParameterizedTest
    @MethodSource("mappers")
    @DisplayName("An empty reply yields empty content list and null numbers")
    void parse_emptyObject_yieldsEmptyContentList(JsonMapper mapper) {
        CourseCohortPageResponseDto dto = mapper.readValue("{}", CourseCohortPageResponseDto.class);

        assertThat(dto.content()).isEmpty();
        assertThat(dto.page()).isNull();
        assertThat(dto.size()).isNull();
        assertThat(dto.totalElements()).isNull();
        assertThat(dto.totalPages()).isNull();
    }

    @Test
    @DisplayName("Direct constructor with null content ensures content is never null")
    void constructor_nullContent_defaultsToEmptyList() {
        CourseCohortPageResponseDto dto = new CourseCohortPageResponseDto(null, 0, 10, 0L, 0);

        assertThat(dto.content()).isNotNull().isEmpty();
    }
}
