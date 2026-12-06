package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Tag("unit")
@DisplayName("CohortArchivedParser")
class CohortArchivedParserTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final CohortArchivedParser parser = new CohortArchivedParser();

    private CohortArchivedParseResult parse(String json) throws Exception {
        JsonNode payload = MAPPER.readTree(json);
        return parser.parse(payload);
    }

    private static String payload(String counts, String validated) {
        return "{\"course_cohort_id\":\"cur-1\",\"course_base_id\":\"base-1\",\"actor_id\":\"u-1\","
                + "\"user_ids\":[\"u-2\"],\"archived_at\":\"2026-12-01T03:00:00Z\""
                + (counts == null ? "" : ",\"final_academic_status_counts\":" + counts)
                + (validated == null ? "" : ",\"validated_enrollments\":" + validated) + "}";
    }

    @Test
    @DisplayName("parse - counts that add up to the total are read as they are, ignoring every other field")
    void parse_validCounts_returnsThem() throws Exception {
        // WHEN
        CohortArchivedParseResult result =
                parse(payload("{\"PROMOTED\":20,\"REGULAR\":8,\"NOT_REGULAR\":2,\"DROPPED_OUT\":1}", "31"));

        // THEN
        assertEquals(CohortArchivedParseResult.Kind.WITH_COUNTS, result.kind());
        assertEquals("cur-1", result.cohort().courseId());
        assertNull(result.cohort().organizationId());
        assertEquals(31, result.cohort().validatedEnrollments());
        assertEquals(Map.of("PROMOTED", 20, "REGULAR", 8, "NOT_REGULAR", 2, "DROPPED_OUT", 1),
                result.cohort().statusCounts());
    }

    @Test
    @DisplayName("parse - a code Courses adds later is stored literally, without classifying it")
    void parse_unknownCode_isKept() throws Exception {
        CohortArchivedParseResult result = parse(payload("{\"PROMOTED\":3,\"EXEMPTED\":2}", "5"));

        assertEquals(CohortArchivedParseResult.Kind.WITH_COUNTS, result.kind());
        assertEquals(2, result.cohort().statusCounts().get("EXEMPTED"));
    }

    @Test
    @DisplayName("parse - a cohort with no validated enrollments has an empty map and a total of zero")
    void parse_emptyCohort_isValid() throws Exception {
        CohortArchivedParseResult result = parse(payload("{}", "0"));

        assertEquals(CohortArchivedParseResult.Kind.WITH_COUNTS, result.kind());
        assertEquals(0, result.cohort().validatedEnrollments());
        assertTrue(result.cohort().statusCounts().isEmpty());
    }

    @Test
    @DisplayName("parse - an event from a Courses version without the fields is not an error")
    void parse_withoutBothFields_isWithoutCounts() throws Exception {
        CohortArchivedParseResult result = parse(payload(null, null));

        assertEquals(CohortArchivedParseResult.Kind.WITHOUT_COUNTS, result.kind());
        assertNull(result.cohort());
    }

    @Test
    @DisplayName("parse - null fields count as absent")
    void parse_nullFields_isWithoutCounts() throws Exception {
        CohortArchivedParseResult result = parse(payload("null", "null"));

        assertEquals(CohortArchivedParseResult.Kind.WITHOUT_COUNTS, result.kind());
    }

    @Test
    @DisplayName("parse - only one of the two fields is malformed")
    void parse_onlyOneField_isInvalid() throws Exception {
        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse(payload("{\"PROMOTED\":1}", null)).kind());
        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse(payload(null, "1")).kind());
    }

    @Test
    @DisplayName("parse - counts that do not add up to the total are rejected, and the reason says both numbers")
    void parse_sumDiffersFromTotal_isInvalid() throws Exception {
        CohortArchivedParseResult result = parse(payload("{\"PROMOTED\":4,\"DROPPED_OUT\":1}", "6"));

        assertEquals(CohortArchivedParseResult.Kind.INVALID, result.kind());
        assertTrue(result.reason().contains("5") && result.reason().contains("6"), result.reason());
    }

    @ParameterizedTest(name = "{index}: counts {0}")
    @ValueSource(strings = {
            "{\"PROMOTED\":-1}",
            "{\"PROMOTED\":1.5}",
            "{\"PROMOTED\":\"1\"}",
            "{\"PROMOTED\":null}",
            "{\"PROMOTED\":3000000000}",
            "{\"\":1}",
            "{\" \":1}",
            "[1]",
            "\"PROMOTED\""})
    @DisplayName("parse - a count that is not a whole number of 0 or more, a blank code or a non-map is rejected")
    void parse_malformedCounts_isInvalid(String counts) throws Exception {
        CohortArchivedParseResult result = parse(payload(counts, "1"));

        assertEquals(CohortArchivedParseResult.Kind.INVALID, result.kind());
        assertNotNull(result.reason());
    }

    @ParameterizedTest(name = "{index}: total {0}")
    @ValueSource(strings = {"-1", "2.5", "\"2\"", "3000000000", "[2]"})
    @DisplayName("parse - a total that is not a whole number of 0 or more is rejected")
    void parse_malformedTotal_isInvalid(String total) throws Exception {
        CohortArchivedParseResult result = parse(payload("{\"PROMOTED\":2}", total));

        assertEquals(CohortArchivedParseResult.Kind.INVALID, result.kind());
    }

    @Test
    @DisplayName("parse - more status codes than the catalog of Courses can have is rejected")
    void parse_tooManyCodes_isInvalid() throws Exception {
        StringBuilder counts = new StringBuilder("{");
        for (int code = 0; code <= CohortArchivedParser.MAX_STATUS_CODES; code++) {
            counts.append(code == 0 ? "" : ",").append("\"CODE_").append(code).append("\":0");
        }
        counts.append('}');

        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse(payload(counts.toString(), "0")).kind());
    }

    @Test
    @DisplayName("parse - a status code longer than the column is rejected")
    void parse_longCode_isInvalid() throws Exception {
        String code = "X".repeat(CohortArchivedParser.MAX_STATUS_CODE_LENGTH + 1);

        assertEquals(CohortArchivedParseResult.Kind.INVALID,
                parse(payload("{\"" + code + "\":1}", "1")).kind());
    }

    @ParameterizedTest(name = "{index}: {0}")
    @ValueSource(strings = {
            "{\"final_academic_status_counts\":{\"PROMOTED\":1},\"validated_enrollments\":1}",
            "{\"course_cohort_id\":\"\",\"final_academic_status_counts\":{\"PROMOTED\":1},\"validated_enrollments\":1}",
            "{\"course_cohort_id\":\"  \",\"final_academic_status_counts\":{\"PROMOTED\":1},\"validated_enrollments\":1}",
            "{\"course_cohort_id\":7,\"final_academic_status_counts\":{\"PROMOTED\":1},\"validated_enrollments\":1}",
            "{\"course_cohort_id\":\"ALL\",\"final_academic_status_counts\":{\"PROMOTED\":1},\"validated_enrollments\":1}",
            "{\"course_cohort_id\":\"all\",\"final_academic_status_counts\":{\"PROMOTED\":1},\"validated_enrollments\":1}"})
    @DisplayName("parse - a missing, blank, non-text or scope-marker cohort id is rejected")
    void parse_badCohortId_isInvalid(String json) throws Exception {
        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse(json).kind());
    }

    @Test
    @DisplayName("parse - a cohort id longer than the column is rejected and the id is trimmed otherwise")
    void parse_cohortIdLength() throws Exception {
        String tooLong = "c".repeat(CohortArchivedParser.MAX_COURSE_ID_LENGTH + 1);
        String longest = "c".repeat(CohortArchivedParser.MAX_COURSE_ID_LENGTH);

        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse(
                "{\"course_cohort_id\":\"" + tooLong + "\",\"final_academic_status_counts\":{},\"validated_enrollments\":0}")
                .kind());
        assertEquals(longest, parse(
                "{\"course_cohort_id\":\" " + longest + " \",\"final_academic_status_counts\":{},"
                        + "\"validated_enrollments\":0}").cohort().courseId());
    }

    @Test
    @DisplayName("parse - a null or non-object payload is rejected")
    void parse_notAnObject_isInvalid() throws Exception {
        assertEquals(CohortArchivedParseResult.Kind.INVALID, parser.parse(null).kind());
        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse("[]").kind());
        assertEquals(CohortArchivedParseResult.Kind.INVALID, parse("null").kind());
    }

    @Test
    @DisplayName("withOrganizationId - keeps the numbers and sets the organization")
    void withOrganizationId_copiesTheCounts() throws Exception {
        CohortArchived parsed = parse(payload("{\"PROMOTED\":2}", "2")).cohort();
        UUID organization = UUID.fromString("11111111-1111-4111-8111-111111111111");

        CohortArchived resolved = parsed.withOrganizationId(organization);

        assertEquals(organization, resolved.organizationId());
        assertEquals(parsed.courseId(), resolved.courseId());
        assertEquals(parsed.validatedEnrollments(), resolved.validatedEnrollments());
        assertEquals(parsed.statusCounts(), resolved.statusCounts());
    }
}
