package ar.edu.utn.frc.tup.p4.events;

import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortActivated;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseCohortArchived;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseMaterialPublished;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CourseSectionAvailabilityChanged;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.CsatSummary;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorAssigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.ProfessorUnassigned;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentEnrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentUnenrolled;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.SurveySummaryClosed;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Wire-level contract of the courses.events payloads: the snake_case aliases that the
 * Notifications consumer reads, the null-omission rules and the defaults of the
 * backward-compatible constructors. A rename here silently breaks external consumers.
 */
class CourseEventPayloadsContractTest {

    private final KafkaEventWire wire = new KafkaEventWire();

    private final ObjectMapper reader = new ObjectMapper();

    private final UUID cohortId = UUID.randomUUID();

    private final UUID baseId = UUID.randomUUID();

    private final UUID userId = UUID.randomUUID();

    private final UUID actorId = UUID.randomUUID();

    private final Instant at = Instant.parse("2026-11-06T12:00:00Z");

    /** Serializes the payload inside a real envelope and returns the payload node. */
    private JsonNode payloadOf(Object payload) throws Exception {
        EventEnvelope<Object> envelope = new EventEnvelope<>(UUID.randomUUID(), "TEST", 1, at, "courses", payload);
        return reader.readTree(wire.serialize(envelope)).path("payload");
    }

    @Test
    void studentEnrolled_exposesUserIdAliasForNotifications() throws Exception {
        JsonNode node = payloadOf(new StudentEnrolled(UUID.randomUUID(), cohortId, userId, "ROSTER", at));

        assertThat(node.path("user_id").asText()).isEqualTo(userId.toString());
        assertThat(node.path("student_id").asText()).isEqualTo(userId.toString());
    }

    @Test
    void studentUnenrolled_exposesUserIdAndActorIdAliases() throws Exception {
        JsonNode node = payloadOf(new StudentUnenrolled(UUID.randomUUID(), cohortId, userId, "WITHDRAWN",
                actorId, at));

        assertThat(node.path("user_id").asText()).isEqualTo(userId.toString());
        assertThat(node.path("actor_id").asText()).isEqualTo(actorId.toString());
        assertThat(node.path("performed_by_user_id").asText()).isEqualTo(actorId.toString());
    }

    @Test
    void professorAssignedAndUnassigned_exposeNotificationAliases() throws Exception {
        JsonNode assigned = payloadOf(new ProfessorAssigned(cohortId, baseId, userId, "TITULAR", actorId, at));
        JsonNode unassigned = payloadOf(new ProfessorUnassigned(cohortId, baseId, userId, actorId, at));

        assertThat(assigned.path("user_id").asText()).isEqualTo(userId.toString());
        assertThat(assigned.path("actor_id").asText()).isEqualTo(actorId.toString());
        assertThat(unassigned.path("user_id").asText()).isEqualTo(userId.toString());
        assertThat(unassigned.path("actor_id").asText()).isEqualTo(actorId.toString());
    }

    @Test
    void cohortActivated_shortConstructors_defaultRecipientsAndActor() {
        LocalDate start = LocalDate.of(2026, 3, 1);
        LocalDate end = LocalDate.of(2026, 7, 1);

        CourseCohortActivated withActor = new CourseCohortActivated(cohortId, baseId, null, start, end, actorId);
        CourseCohortActivated minimal = new CourseCohortActivated(cohortId, baseId, null, start, end);

        assertThat(withActor.userIds()).isEmpty();
        assertThat(withActor.actorId()).isEqualTo(actorId);
        assertThat(minimal.userIds()).isEmpty();
        assertThat(minimal.actorId()).isNull();
    }

    @Test
    void cohortArchived_nullCollections_becomeEmptyAndCountsStartAtZero() {
        CourseCohortArchived archived = new CourseCohortArchived(cohortId, baseId, at);

        assertThat(archived.userIds()).isEmpty();
        assertThat(archived.finalAcademicStatusCounts()).isEmpty();
        assertThat(archived.validatedEnrollments()).isZero();
        assertThat(archived.actorId()).isNull();
    }

    @Test
    void cohortArchived_compactConstructor_makesDefensiveImmutableCopies() {
        List<UUID> recipients = new java.util.ArrayList<>(List.of(userId));
        Map<String, Long> counts = new java.util.HashMap<>(Map.of("APPROVED", 3L));

        CourseCohortArchived archived = new CourseCohortArchived(cohortId, baseId, actorId, recipients, at,
                counts, 3L);
        recipients.add(UUID.randomUUID());
        counts.put("FAILED", 1L);

        assertThat(archived.userIds()).containsExactly(userId);
        assertThat(archived.finalAcademicStatusCounts()).containsOnlyKeys("APPROVED");
        assertThatThrownBy(() -> archived.userIds().add(UUID.randomUUID()))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void cohortArchived_nullArguments_areNormalizedByTheCompactConstructor() {
        CourseCohortArchived archived = new CourseCohortArchived(cohortId, baseId, null, null, at, null, 0L);

        assertThat(archived.userIds()).isEmpty();
        assertThat(archived.finalAcademicStatusCounts()).isEmpty();
    }

    @Test
    void sectionAvailabilityChanged_rejectsEmptyOrInvertedWindow() {
        UUID sectionId = UUID.randomUUID();
        Instant later = at.plusSeconds(3600);

        assertThatThrownBy(() -> new CourseSectionAvailabilityChanged(cohortId, sectionId, later, at, at))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CourseSectionAvailabilityChanged(cohortId, sectionId, at, at, at))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sectionAvailabilityChanged_openEndedWindowsAreAllowed() {
        UUID sectionId = UUID.randomUUID();

        assertThat(new CourseSectionAvailabilityChanged(cohortId, sectionId, at, null, at).availableUntil())
                .isNull();
        assertThat(new CourseSectionAvailabilityChanged(cohortId, sectionId, null, at, at).availableFrom())
                .isNull();
        assertThat(new CourseSectionAvailabilityChanged(cohortId, sectionId, null, null, at)).isNotNull();
    }

    @Test
    void surveySummaryClosed_omitsAbsentCsatAndNps() throws Exception {
        JsonNode node = payloadOf(new SurveySummaryClosed(cohortId, 30L, 12L, null, null));

        assertThat(node.has("csat")).isFalse();
        assertThat(node.has("nps")).isFalse();
        assertThat(node.path("eligible_students").asLong()).isEqualTo(30L);
        assertThat(node.path("submissions").asLong()).isEqualTo(12L);
    }

    @Test
    void csatSummary_omitsNullAbstentionsButKeepsZero() throws Exception {
        JsonNode without = payloadOf(new CsatSummary(Map.of("5", 2L), null));
        JsonNode zero = payloadOf(new CsatSummary(Map.of("5", 2L), 0L));

        assertThat(without.has("abstentions")).isFalse();
        assertThat(zero.path("abstentions").asLong()).isZero();
    }

    @Test
    void materialPublished_nullFieldsAreLeftOutOfTheMessage() throws Exception {
        CourseMaterialPublished material = new CourseMaterialPublished(UUID.randomUUID(), 1, "LINK", null, null,
                null, null, null, "https://example.org/doc", null, cohortId, null, null, "Intro", "es", null, at,
                "Intro", null, null, null, null, null, null);

        JsonNode node = payloadOf(material);

        assertThat(node.path("url").asText()).isEqualTo("https://example.org/doc");
        assertThat(node.has("object")).isFalse();
        assertThat(node.has("repository")).isFalse();
        assertThat(node.has("size_bytes")).isFalse();
    }
}
