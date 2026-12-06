package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import ar.edu.utn.frc.tup.p4.reporting.services.challengeformat.ChallengeField;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Stream;

/**
 * Finds the course (cohort) and the challenge of an ingested event in its
 * stored payload (HU21, S3-19; #223). An event without a course belongs to
 * the platform. It never throws: a missing, blank or unreadable payload has
 * neither, and so has a value that is not a text or a number.
 */
@Component
@RequiredArgsConstructor
public class EventCourseResolver {

    /**
     * Where the courses events write the cohort. Read first, as
     * RosterEnrollmentParser does, so an event that carries both a cohort and a
     * course code shows the same identifier as the course projections.
     */
    private static final List<String> COHORT_POINTERS = List.of("/course_cohort_id", "/courseCohortId");

    /**
     * Where each team writes the course: the cohort of the courses events, then
     * the pointers of ChallengeField.COURSE (contratos-kafka v8 first, then the
     * older names the parsers still accept), so a name added there is read here
     * too.
     */
    private static final List<String> COURSE_POINTERS = Stream.concat(
            COHORT_POINTERS.stream(), ChallengeField.COURSE.paths(true).stream()).toList();

    /**
     * Where each team writes the challenge: the pointers of
     * ChallengeField.CHALLENGE, v8 name first, as the attempt parsers read it.
     */
    private static final List<String> CHALLENGE_POINTERS = ChallengeField.CHALLENGE.paths(true);

    /** Reader of the stored payload. */
    private final ObjectMapper objectMapper;

    /**
     * Course of an event, or null when it has none.
     *
     * @param payload the stored payload of the event, JSON text or null
     * @return the course id, trimmed; null for a platform event
     */
    public String courseIdOf(String payload) {
        return firstValue(payload, COURSE_POINTERS);
    }

    /**
     * Challenge of an event, or null when it has none.
     *
     * @param payload the stored payload of the event, JSON text or null
     * @return the challenge id, trimmed; null when the event names no challenge
     */
    public String challengeIdOf(String payload) {
        return firstValue(payload, CHALLENGE_POINTERS);
    }

    // First pointer, in order, that holds a non-blank text or a number.
    private String firstValue(String payload, List<String> pointers) {
        JsonNode root = readObject(payload);
        if (root == null) {
            return null;
        }
        for (String pointer : pointers) {
            JsonNode value = root.at(pointer);
            if (value.isTextual() || value.isNumber()) {
                String text = value.asText().trim();
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return null;
    }

    // The payload as a JSON object, or null when it is missing, unreadable or
    // not an object.
    private JsonNode readObject(String payload) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(payload);
        } catch (JsonProcessingException unreadable) {
            return null;
        }
        return root != null && root.isObject() ? root : null;
    }
}
