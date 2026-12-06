package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link SurveySubmittedParser}.
 */
@Tag("unit")
@DisplayName("SurveySubmittedParser unit tests")
class SurveySubmittedParserTest {

    private ObjectMapper objectMapper;
    private SurveySubmittedParser parser;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        parser = new SurveySubmittedParser(objectMapper);
    }

    @Test
    @DisplayName("parse with null payload returns empty")
    void parse_whenPayloadIsNull_returnsEmpty() {
        // GIVEN
        JsonNode nullNode = null;

        // WHEN
        Optional<SurveyAnswered> result = parser.parse(nullNode);

        // THEN
        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("parse with JsonNull node returns empty")
    void parse_whenPayloadIsJsonNull_returnsEmpty() {
        // GIVEN
        JsonNode jsonNull = objectMapper.nullNode();

        // WHEN
        Optional<SurveyAnswered> result = parser.parse(jsonNull);

        // THEN
        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("parse with missing or blank courseId returns empty")
    void parse_whenCourseIdMissingOrBlank_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode missingCourse = objectMapper.readTree("{\"dimension\":\"COURSE\",\"stars\":5}");
        JsonNode blankCourse = objectMapper.readTree("{\"course_id\":\"   \",\"dimension\":\"COURSE\",\"stars\":5}");

        // WHEN
        Optional<SurveyAnswered> resMissing = parser.parse(missingCourse);
        Optional<SurveyAnswered> resBlank = parser.parse(blankCourse);

        // THEN
        assertFalse(resMissing.isPresent());
        assertFalse(resBlank.isPresent());
    }

    @Test
    @DisplayName("parse with missing, blank or unknown dimension returns empty")
    void parse_whenDimensionInvalid_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode missingDimension = objectMapper.readTree("{\"course_id\":\"COH-1\",\"stars\":5}");
        JsonNode blankDimension = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"  \",\"stars\":5}");
        JsonNode unknownDimension = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"TEACHER\",\"stars\":5}");

        // WHEN
        Optional<SurveyAnswered> resMissing = parser.parse(missingDimension);
        Optional<SurveyAnswered> resBlank = parser.parse(blankDimension);
        Optional<SurveyAnswered> resUnknown = parser.parse(unknownDimension);

        // THEN
        assertFalse(resMissing.isPresent());
        assertFalse(resBlank.isPresent());
        assertFalse(resUnknown.isPresent());
    }

    @Test
    @DisplayName("parse parses valid dimensions case-insensitively with trimmed courseId")
    void parse_whenValidDimensions_parsesCorrectly() throws Exception {
        // GIVEN
        JsonNode courseNode = objectMapper.readTree("{\"course_id\":\"  COH-1  \",\"dimension\":\"course\",\"stars\":4}");
        JsonNode contentNode = objectMapper.readTree("{\"courseId\":\"COH-2\",\"dimension\":\"CONTENT\",\"stars\":3}");

        // WHEN
        Optional<SurveyAnswered> courseAns = parser.parse(courseNode);
        Optional<SurveyAnswered> contentAns = parser.parse(contentNode);

        // THEN
        assertTrue(courseAns.isPresent());
        assertEquals("COH-1", courseAns.get().courseId());
        assertEquals(SurveyDimension.COURSE, courseAns.get().dimension());
        assertEquals(4, courseAns.get().stars());
        assertFalse(courseAns.get().abstention());

        assertTrue(contentAns.isPresent());
        assertEquals("COH-2", contentAns.get().courseId());
        assertEquals(SurveyDimension.CONTENT, contentAns.get().dimension());
        assertEquals(3, contentAns.get().stars());
        assertFalse(contentAns.get().abstention());
    }

    @Test
    @DisplayName("parse with stars above 5 discards event as invalid data")
    void parse_whenStarsAbove5_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode payload = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"COURSE\",\"stars\":9}");

        // WHEN
        Optional<SurveyAnswered> result = parser.parse(payload);

        // THEN
        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("parse with null, zero or negative stars without abstention discards event")
    void parse_whenStarsNullOrZeroOrNegativeWithoutAbstention_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode nullStars = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"COURSE\"}");
        JsonNode zeroStars = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"COURSE\",\"stars\":0}");
        JsonNode negativeStars = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"COURSE\",\"stars\":-2}");

        // WHEN
        Optional<SurveyAnswered> resNull = parser.parse(nullStars);
        Optional<SurveyAnswered> resZero = parser.parse(zeroStars);
        Optional<SurveyAnswered> resNeg = parser.parse(negativeStars);

        // THEN
        assertFalse(resNull.isPresent());
        assertFalse(resZero.isPresent());
        assertFalse(resNeg.isPresent());
    }

    @Test
    @DisplayName("parse with explicit abstention true ignores stars and treats as abstention")
    void parse_whenExplicitAbstentionTrue_treatsAsAbstention() throws Exception {
        // GIVEN
        JsonNode payload = objectMapper.readTree(
                "{\"course_id\":\"COH-1\",\"dimension\":\"COURSE\",\"stars\":5,\"abstention\":true}");

        // WHEN
        Optional<SurveyAnswered> result = parser.parse(payload);

        // THEN
        assertTrue(result.isPresent());
        assertTrue(result.get().abstention());
        assertEquals(0, result.get().stars());
    }

    @Test
    @DisplayName("parse with non-object json node returns empty")
    void parse_whenArrayOrScalarNode_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode arrayNode = objectMapper.readTree("[\"item1\"]");

        // WHEN
        Optional<SurveyAnswered> result = parser.parse(arrayNode);

        // THEN
        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("parse with courseId ALL or exceeds 64 characters returns empty")
    void parse_whenCourseIdIsAllOrExceeds64Chars_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode allUpper = objectMapper.readTree("{\"course_id\":\"ALL\",\"dimension\":\"COURSE\",\"stars\":5}");
        JsonNode allLower = objectMapper.readTree("{\"course_id\":\"all\",\"dimension\":\"COURSE\",\"stars\":5}");
        String longId = "C".repeat(65);
        JsonNode tooLong = objectMapper.readTree("{\"course_id\":\"" + longId + "\",\"dimension\":\"COURSE\",\"stars\":5}");

        // WHEN
        Optional<SurveyAnswered> resUpper = parser.parse(allUpper);
        Optional<SurveyAnswered> resLower = parser.parse(allLower);
        Optional<SurveyAnswered> resTooLong = parser.parse(tooLong);

        // THEN
        assertFalse(resUpper.isPresent());
        assertFalse(resLower.isPresent());
        assertFalse(resTooLong.isPresent());
    }

    @Test
    @DisplayName("parse with float stars rejects instead of truncating")
    void parse_whenStarsIsFloat_returnsEmpty() throws Exception {
        // GIVEN
        JsonNode floatStars = objectMapper.readTree("{\"course_id\":\"COH-1\",\"dimension\":\"COURSE\",\"stars\":4.5}");

        // WHEN
        Optional<SurveyAnswered> result = parser.parse(floatStars);

        // THEN
        assertFalse(result.isPresent());
    }
}
