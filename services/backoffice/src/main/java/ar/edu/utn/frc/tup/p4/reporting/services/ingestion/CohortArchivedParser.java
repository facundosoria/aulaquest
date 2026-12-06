package ar.edu.utn.frc.tup.p4.reporting.services.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Parses the {@code COURSE_COHORT_ARCHIVED} payload (tpi-course#289): the
 * {@code final_academic_status_counts} map (literal code to enrollments)
 * and their total {@code validated_enrollments}. Other fields are ignored.
 * The numbers must be whole, not negative, and add up to the total, else
 * the event is not stored. An event without both fields comes from an
 * older Courses and is no error.
 */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class CohortArchivedParser {

    /** Maximum allowed characters for the cohort id (column width). */
    public static final int MAX_COURSE_ID_LENGTH = 64;

    /** Marker course id forbidden by the database constraint. */
    public static final String ALL_COURSES_SCOPE_MARKER = "ALL";

    /** Most status codes a cohort may carry; Courses has a handful. */
    static final int MAX_STATUS_CODES = 32;

    /** Longest status code accepted. */
    static final int MAX_STATUS_CODE_LENGTH = 64;

    /** Field of the cohort identifier. */
    private static final String COHORT_FIELD = "course_cohort_id";

    /** Field of the counts by status. */
    private static final String COUNTS_FIELD = "final_academic_status_counts";

    /** Field of the total of validated enrollments. */
    private static final String VALIDATED_FIELD = "validated_enrollments";

    /**
     * Reads the payload of an archived cohort.
     *
     * @param payload raw payload JSON node
     * @return the counts, a note that there are none, or why it is malformed
     */
    public CohortArchivedParseResult parse(JsonNode payload) {
        if (payload == null || !payload.isObject()) {
            return CohortArchivedParseResult.invalid(
                    "payload is not an object");
        }
        String courseId = courseIdOf(payload);
        if (courseId == null) {
            return CohortArchivedParseResult.invalid(
                    COHORT_FIELD + " is missing or not a valid cohort id");
        }
        JsonNode counts = payload.get(COUNTS_FIELD);
        JsonNode validated = payload.get(VALIDATED_FIELD);
        boolean hasCounts = counts != null && !counts.isNull();
        boolean hasValidated = validated != null && !validated.isNull();
        if (!hasCounts && !hasValidated) {
            return CohortArchivedParseResult.withoutCounts();
        }
        if (hasCounts != hasValidated) {
            return CohortArchivedParseResult.invalid(
                    COUNTS_FIELD + " and " + VALIDATED_FIELD + " go together");
        }
        return withCounts(courseId, counts, validated);
    }

    // Both fields are there: they must be whole numbers that add up.
    private static CohortArchivedParseResult withCounts(
            String courseId, JsonNode counts, JsonNode validated) {
        Integer total = wholeNumber(validated);
        if (total == null) {
            return CohortArchivedParseResult.invalid(
                    VALIDATED_FIELD + " is not a whole number of 0 or more");
        }
        Optional<Map<String, Integer>> parsed = statusCounts(counts);
        if (parsed.isEmpty()) {
            return CohortArchivedParseResult.invalid(COUNTS_FIELD
                    + " is not a map of status code to a whole number of 0 or more");
        }
        Map<String, Integer> byStatus = parsed.get();
        long sum = byStatus.values().stream()
                .mapToLong(Integer::longValue).sum();
        if (sum != total) {
            return CohortArchivedParseResult.invalid(COUNTS_FIELD
                    + " add up to " + sum + " but " + VALIDATED_FIELD
                    + " is " + total);
        }
        return CohortArchivedParseResult.withCounts(
                new CohortArchived(courseId, null, total, byStatus));
    }

    private static String courseIdOf(JsonNode payload) {
        JsonNode node = payload.get(COHORT_FIELD);
        if (node == null || !node.isTextual() || node.asText().isBlank()) {
            return null;
        }
        String courseId = node.asText().trim();
        boolean isScopeMarker =
                ALL_COURSES_SCOPE_MARKER.equalsIgnoreCase(courseId);
        boolean tooLong = courseId.length() > MAX_COURSE_ID_LENGTH;
        return isScopeMarker || tooLong ? null : courseId;
    }

    // Empty when the map breaks any rule: a rejected event is stored whole.
    private static Optional<Map<String, Integer>> statusCounts(
            JsonNode counts) {
        if (!counts.isObject() || counts.size() > MAX_STATUS_CODES) {
            return Optional.empty();
        }
        Map<String, Integer> byStatus = new LinkedHashMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = counts.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            Integer count = wholeNumber(field.getValue());
            if (count == null || !isStatusCode(field.getKey())) {
                return Optional.empty();
            }
            byStatus.put(field.getKey(), count);
        }
        return Optional.of(Collections.unmodifiableMap(byStatus));
    }

    private static boolean isStatusCode(String code) {
        return !code.isBlank() && code.length() <= MAX_STATUS_CODE_LENGTH;
    }

    // A count is a whole number and never negative: "5" or 5.5 are not.
    private static Integer wholeNumber(JsonNode node) {
        if (!node.isIntegralNumber() || !node.canConvertToInt()
                || node.intValue() < 0) {
            return null;
        }
        return node.intValue();
    }
}
