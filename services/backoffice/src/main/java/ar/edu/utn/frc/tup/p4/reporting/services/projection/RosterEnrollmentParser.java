package ar.edu.utn.frc.tup.p4.reporting.services.projection;

import ar.edu.utn.frc.tup.p4.reporting.entities.IngestedEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Reads T02 course roster events stored in {@code ingested_event} into a
 * {@link RosterEnrollment}.
 *
 * <p>Supports official {@code STUDENT_ENROLLED} and {@code STUDENT_UNENROLLED}
 * events from T02, as well as legacy {@code ROSTER_UPDATED} events with
 * attribute tolerance (Alternative 2).</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RosterEnrollmentParser {

    /** Legacy event type for roster changes. */
    public static final String ROSTER_UPDATED = "ROSTER_UPDATED";

    /** Official event type for validated student enrollment from T02. */
    public static final String STUDENT_ENROLLED = "STUDENT_ENROLLED";

    /** Official event type for student unenrollment from T02. */
    public static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /** Change values that mean the student left the course. */
    private static final Set<String> UNENROLL_CHANGES = Set.of(
            "UNENROLLED", "REMOVED", "DROPPED", "WITHDRAWAL");

    /** JSON mapper used to read the stored payload. */
    private final ObjectMapper objectMapper;

    /**
     * Normalizes a stored roster change event.
     *
     * @param event an ingested event from T02
     * @return normalized roster enrollment, or empty if not applicable
     */
    public Optional<RosterEnrollment> parse(IngestedEvent event) {
        if (event == null || event.getPayload() == null) {
            log.warn("Skipping roster event: null event or payload");
            return Optional.empty();
        }
        JsonNode payload = parsePayload(event);
        if (payload == null) {
            return Optional.empty();
        }

        Optional<RosterAction> action = resolveAction(event.getEventType(), payload);
        if (action.isEmpty()) {
            return Optional.empty();
        }

        String courseId = ChallengeOutcomeParser.firstText(payload,
                "courseCohortId", "course_cohort_id", "courseId", "course_id", "id_course");
        String studentId = ChallengeOutcomeParser.firstText(payload,
                "studentId", "student_id", "userId", "user_id", "id_user");
        if (courseId == null || studentId == null) {
            log.warn("Skipping {} eventId={}: missing course or student identifier",
                    event.getEventType(), event.getEventId());
            return Optional.empty();
        }

        String timestampText = ChallengeOutcomeParser.firstText(payload,
                "enrolledAt", "enrolled_at", "unenrolledAt", "unenrolled_at", "changedAt", "changed_at");
        OffsetDateTime effectiveTime = ChallengeOutcomeParser.instantOr(timestampText, event.getOccurredAt());

        return Optional.of(new RosterEnrollment(courseId, studentId, effectiveTime, action.get()));
    }

    private JsonNode parsePayload(IngestedEvent event) {
        try {
            JsonNode payload = objectMapper.readTree(event.getPayload());
            if (!payload.isObject()) {
                log.warn("Skipping {} eventId={}: payload is not an object",
                        event.getEventType(), event.getEventId());
                return null;
            }
            return payload;
        } catch (JsonProcessingException e) {
            log.warn("Skipping {} eventId={}: unreadable payload",
                    event.getEventType(), event.getEventId());
            return null;
        }
    }

    private Optional<RosterAction> resolveAction(String eventType, JsonNode payload) {
        if (STUDENT_UNENROLLED.equalsIgnoreCase(eventType)) {
            return Optional.of(RosterAction.UNENROLL);
        }
        if (STUDENT_ENROLLED.equalsIgnoreCase(eventType)) {
            return Optional.of(RosterAction.ENROLL);
        }
        if (ROSTER_UPDATED.equalsIgnoreCase(eventType)) {
            return Optional.of(resolveRosterUpdatedAction(payload));
        }
        log.debug("Event {} is not a recognized roster event type", eventType);
        return Optional.empty();
    }

    private RosterAction resolveRosterUpdatedAction(JsonNode payload) {
        String change = ChallengeOutcomeParser.firstText(payload, "change", "action", "status");
        if (change != null && UNENROLL_CHANGES.contains(change.toUpperCase(Locale.ROOT))) {
            return RosterAction.UNENROLL;
        }
        return RosterAction.ENROLL;
    }
}
