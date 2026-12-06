package ar.edu.utn.frc.tup.p4.reporting.dtos.access;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Field by field reading of the course-service (T02) teaching membership answer:
 * every snake_case name of its OpenAPI maps to its property, and anything T02
 * adds later is ignored.
 */
@Tag("unit")
@DisplayName("T02TeachingMembershipDto")
class T02TeachingMembershipDtoTest {

    private static final String COHORT_ID = "11111111-1111-4111-8111-111111111111";
    private static final String USER_ID = "22222222-2222-4222-8222-222222222222";

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    @DisplayName("Every snake_case field of the T02 answer is mapped to its property")
    void read_fullAnswer_mapsEveryField() {
        // GIVEN
        String json = "{\"course_cohort_id\":\"" + COHORT_ID + "\",\"user_id\":\"" + USER_ID
                + "\",\"active\":true,\"role\":\"PROFESSOR_READ_ONLY\"}";

        // WHEN
        T02TeachingMembershipDto dto = mapper.readValue(json, T02TeachingMembershipDto.class);

        // THEN
        assertEquals(COHORT_ID, dto.getCourseCohortId());
        assertEquals(USER_ID, dto.getUserId());
        assertEquals(Boolean.TRUE, dto.getActive());
        assertEquals("PROFESSOR_READ_ONLY", dto.getRole());
    }

    @Test
    @DisplayName("An inactive assignment keeps active false")
    void read_inactiveAssignment_hasActiveFalse() {
        // GIVEN
        String json = "{\"course_cohort_id\":\"" + COHORT_ID + "\",\"active\":false,\"role\":\"PROFESSOR\"}";

        // WHEN
        T02TeachingMembershipDto dto = mapper.readValue(json, T02TeachingMembershipDto.class);

        // THEN
        assertEquals(Boolean.FALSE, dto.getActive());
        assertNull(dto.getUserId());
    }

    @Test
    @DisplayName("A role that T02 adds later is kept as plain text")
    void read_unknownRole_isKeptAsText() {
        // GIVEN
        String json = "{\"role\":\"TEACHING_ASSISTANT\",\"active\":true}";

        // WHEN
        T02TeachingMembershipDto dto = mapper.readValue(json, T02TeachingMembershipDto.class);

        // THEN
        assertEquals("TEACHING_ASSISTANT", dto.getRole());
    }

    @Test
    @DisplayName("Fields that T02 adds later are ignored")
    void read_unknownFields_areIgnored() {
        // GIVEN
        String json = "{\"role\":\"PROFESSOR\",\"active\":true,\"added_later\":{\"x\":1}}";

        // WHEN
        T02TeachingMembershipDto dto = mapper.readValue(json, T02TeachingMembershipDto.class);

        // THEN
        assertEquals("PROFESSOR", dto.getRole());
        assertEquals(Boolean.TRUE, dto.getActive());
    }

    @Test
    @DisplayName("The camelCase names are not the wire names")
    void read_camelCaseNames_areNotMapped() {
        // GIVEN
        String json = "{\"courseCohortId\":\"" + COHORT_ID + "\",\"userId\":\"" + USER_ID + "\",\"role\":\"PROFESSOR\"}";

        // WHEN
        T02TeachingMembershipDto dto = mapper.readValue(json, T02TeachingMembershipDto.class);

        // THEN
        assertNull(dto.getCourseCohortId());
        assertNull(dto.getUserId());
    }
}
