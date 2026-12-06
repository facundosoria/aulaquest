package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

/**
 * Consumes {@code courses.events} and keeps cohort communities in sync.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class CourseCohortEventsConsumer extends AbstractConsumer {

    /** Event type that provisions the community of the activated cohort. */
    private static final String COURSE_COHORT_ACTIVATED = "COURSE_COHORT_ACTIVATED";

    /** Event type that archives the community of the cohort. */
    private static final String COURSE_COHORT_ARCHIVED = "COURSE_COHORT_ARCHIVED";

    /** Event type that notifies a student unenrollment. */
    private static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";

    /** Event type that notifies a professor unassignment. */
    private static final String PROFESSOR_UNASSIGNED = "PROFESSOR_UNASSIGNED";

    /** Payload field carrying the cohort identifier. */
    private static final String COURSE_COHORT_ID = "course_cohort_id";

    /** Payload field carrying the student identifier. */
    private static final String STUDENT_ID = "student_id";

    /** Payload field carrying the professor identifier. */
    private static final String PROFESSOR_ID = "professor_id";

    /** Payload field carrying the unenrollment timestamp. */
    private static final String UNENROLLED_AT = "unenrolled_at";

    /** Payload field carrying the unassignment timestamp. */
    private static final String UNASSIGNED_AT = "unassigned_at";

    /** Payload field carrying the archival timestamp. */
    private static final String ARCHIVED_AT = "archived_at";

    /** Contract version consumed from {@code courses.events}. */
    private static final int EXPECTED_VERSION = 1;

    /** Reason recorded when revoking moderator due to student unenrollment. */
    private static final String REVOCATION_REASON_UNENROLLED = "STUDENT_UNENROLLED";

    /** Logger of the courses consumer. */
    private static final Logger LOG = LoggerFactory.getLogger(CourseCohortEventsConsumer.class);

    /** Cohort community use cases. */
    private final CohortCommunityService cohortCommunityService;

    /** Cohort membership cache and query port. */
    private final CohortMembershipPort cohortMembershipPort;

    /** Cohort permission and moderator management service. */
    private final CohortPermissionService cohortPermissionService;

    /**
     * Constructor with dependency injection.
     *
     * @param pObjectMapper Jackson mapper used to read the envelope
     * @param pProcessedEventRepository deduplication store of processed events
     * @param pCohortCommunityService cohort community use cases
     * @param pCohortMembershipPort cohort membership port
     * @param pCohortPermissionService cohort permission service
     * @param coursesProducer expected producer of {@code courses.events}
     */
    @Autowired
    public CourseCohortEventsConsumer(final ObjectMapper pObjectMapper,
                                      final ProcessedEventRepository pProcessedEventRepository,
                                      final CohortCommunityService pCohortCommunityService,
                                      final CohortMembershipPort pCohortMembershipPort,
                                      final CohortPermissionService pCohortPermissionService,
                                      @Value("${app.events.courses.producer:tema-02-cursos-matricula}")
                                      final String coursesProducer) {
        super(pObjectMapper, pProcessedEventRepository, coursesProducer, EXPECTED_VERSION);
        this.cohortCommunityService = pCohortCommunityService;
        this.cohortMembershipPort = pCohortMembershipPort;
        this.cohortPermissionService = pCohortPermissionService;
    }

    /**
     * Adapts a {@code courses.events} record and delegates validation,
     * deduplication and dispatch to {@link #handle}.
     *
     * @param record raw envelope record
     * @param acknowledgment offset acknowledgment
     */
    @KafkaListener(
            topics = "${app.events.courses.topic:courses.events}",
            groupId = "${app.events.courses.group-id:community-service-courses}")
    public void listen(final ConsumerRecord<String, String> record, final Acknowledgment acknowledgment) {
        handle(record.value(), record.topic(), acknowledgment, organizationHeader(record));
    }

    /**
     * Only the handled types need an organization; other event types are skipped
     * before the organization check.
     *
     * @param eventType event type of the envelope
     * @return true for the types this consumer processes
     */
    @Override
    protected boolean requiresOrganization(final String eventType) {
        return COURSE_COHORT_ACTIVATED.equals(eventType) || COURSE_COHORT_ARCHIVED.equals(eventType)
                || STUDENT_UNENROLLED.equals(eventType) || PROFESSOR_UNASSIGNED.equals(eventType);
    }

    /**
     * Handles cohort events (activation, archival, unenrollment, unassignment),
     * filtering duplicates and unhandled event types.
     *
     * @param envelope validated envelope
     * @param payload event payload
     * @param topic event topic
     */
    @Override
    protected void processEvent(final Envelope envelope, final JsonNode payload, final String topic) {
        final String eventType = envelope.eventType();
        final boolean isActivated = COURSE_COHORT_ACTIVATED.equals(eventType);
        final boolean isArchived = COURSE_COHORT_ARCHIVED.equals(eventType);
        final boolean isStudentUnenrolled = STUDENT_UNENROLLED.equals(eventType);
        final boolean isProfessorUnassigned = PROFESSOR_UNASSIGNED.equals(eventType);

        if (!isActivated && !isArchived && !isStudentUnenrolled && !isProfessorUnassigned) {
            LOG.info("Ignoring event_type={} on courses.events", eventType);
            return;
        }

        final UUID eventId = UUID.fromString(envelope.eventId());
        final UUID organizationId = resolveOrganization(envelope);
        final UUID cohortId = cohortIdOf(payload, eventType);

        if (isAlreadyProcessed(eventId, topic, organizationId)) {
            LOG.info("Ignoring duplicate event_id={} on {}", eventId, topic);
            return;
        }

        cohortCommunityService.validateEventOrganization(cohortId, organizationId);

        if (isActivated) {
            cohortCommunityService.ensureProvisioned(cohortId, organizationId);
        } else if (isArchived) {
            cohortCommunityService.archive(cohortId, parseTimestamp(payload, ARCHIVED_AT), organizationId);
        } else if (isStudentUnenrolled) {
            final UUID studentId = requiredUuid(payload, STUDENT_ID, eventType);
            final Instant unenrolledAt = parseTimestamp(payload, UNENROLLED_AT);
            cohortMembershipPort.invalidateMembership(cohortId, studentId, organizationId);
            cohortPermissionService.revokeActiveModerators(
                    cohortId, studentId, organizationId, unenrolledAt, REVOCATION_REASON_UNENROLLED);
        } else {
            final UUID professorId = requiredUuid(payload, PROFESSOR_ID, eventType);
            cohortMembershipPort.invalidateMembership(cohortId, professorId, organizationId);
        }

        markProcessed(eventId, topic, organizationId);
    }

    private static UUID cohortIdOf(final JsonNode payload, final String eventType) {
        return requiredUuid(payload, COURSE_COHORT_ID, eventType);
    }

    private static UUID requiredUuid(final JsonNode payload, final String fieldName, final String eventType) {
        final JsonNode node = payload == null ? null : payload.get(fieldName);
        if (node == null || node.isNull() || node.asText().isBlank()) {
            throw new IllegalArgumentException(
                    eventType + " without a usable " + fieldName);
        }
        return UUID.fromString(node.asText());
    }

    private static Instant parseTimestamp(final JsonNode payload, final String fieldName) {
        if (payload == null) {
            return null;
        }
        final JsonNode node = payload.get(fieldName);
        if (node == null || node.isNull() || node.asText().isBlank()) {
            return null;
        }
        return Instant.parse(node.asText());
    }
}
