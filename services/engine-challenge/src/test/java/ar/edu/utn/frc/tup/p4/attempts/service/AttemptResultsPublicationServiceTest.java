package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.CurrentUser;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressAccessPolicy;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsRequest;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.PublishAttemptResultsResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.events.ChallengeEventTypes;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Verifies manual node results publication against the real JPA repository and outbox (#614). */
@SpringBootTest
@Transactional
class AttemptResultsPublicationServiceTest {

    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final CurrentUser PROFESSOR = new CurrentUser(
            PROFESSOR_ID, false, TestOrganizations.TEST_ORGANIZATION);
    private static final UUID COURSE_ID = UUID.randomUUID();
    private static final UUID NODE_ID = UUID.randomUUID();
    private static final UUID OTHER_NODE_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID STUDENT_A = UUID.randomUUID();
    private static final UUID STUDENT_B = UUID.randomUUID();
    private static final List<String> PROFESSOR_ROLES = List.of("ROLE_PROFESSOR");
    private static final Instant FIXED_NOW = Instant.parse("2026-11-23T10:00:00Z");

    @Autowired
    private AttemptRepository attemptRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProgressAccessPolicy accessPolicy;

    private AttemptResultsPublicationService service;

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(FIXED_NOW, ZoneOffset.UTC);
        ChallengeResultsPublishedOutbox outbox = new ChallengeResultsPublishedOutbox(
                outboxEventRepository, objectMapper, clock);
        service = new AttemptResultsPublicationService(attemptRepository, accessPolicy, outbox, clock);
        doNothing().when(accessPolicy).validateCourseAccess(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Publishes all closed attempts of the node for the whole course and emits one outbox event")
    void publishesWholeCourseAndEmitsOutboxEvent() throws Exception {
        AttemptEntity completedA = saveAttempt(STUDENT_A, NODE_ID, AttemptStatus.COMPLETED);
        AttemptEntity failedB = saveAttempt(STUDENT_B, NODE_ID, AttemptStatus.FAILED);
        AttemptEntity otherNode = saveAttempt(STUDENT_A, OTHER_NODE_ID, AttemptStatus.COMPLETED);

        PublishAttemptResultsResponse response = service.publish(
                PROFESSOR, PROFESSOR_ROLES, COURSE_ID, NODE_ID, CHALLENGE_ID,
                new PublishAttemptResultsRequest(null, "Exam finished early"));

        assertThat(response.courseId()).isEqualTo(COURSE_ID);
        assertThat(response.nodeId()).isEqualTo(NODE_ID);
        assertThat(response.challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(response.studentId()).isNull();
        assertThat(response.publishedAttempts()).isEqualTo(2);
        assertThat(response.publishedAt()).isEqualTo(FIXED_NOW);

        AttemptEntity reloadedA = attemptRepository.findById(completedA.getId()).orElseThrow();
        AttemptEntity reloadedB = attemptRepository.findById(failedB.getId()).orElseThrow();
        AttemptEntity reloadedOther = attemptRepository.findById(otherNode.getId()).orElseThrow();

        assertThat(reloadedA.getResultsPublishedAt()).isEqualTo(FIXED_NOW);
        assertThat(reloadedA.getResultsPublishedBy()).isEqualTo(PROFESSOR_ID);
        assertThat(reloadedA.getResultsPublishedReason()).isEqualTo("Exam finished early");
        assertThat(reloadedB.getResultsPublishedAt()).isEqualTo(FIXED_NOW);
        assertThat(reloadedOther.getResultsPublishedAt()).isNull();

        List<OutboxEventEntity> events = outboxEventRepository.findAll().stream()
                .filter(event -> ChallengeEventTypes.CHALLENGE_RESULTS_PUBLISHED.equals(event.getEventType())
                        && CHALLENGE_ID.equals(event.getAggregateId()))
                .toList();
        assertThat(events).hasSize(1);

        JsonNode envelope = objectMapper.readTree(events.getFirst().getPayload());
        assertThat(envelope.path("event_type").asText()).isEqualTo(ChallengeEventTypes.CHALLENGE_RESULTS_PUBLISHED);
        JsonNode payload = envelope.path("payload");
        assertThat(payload.path("course_id").asText()).isEqualTo(COURSE_ID.toString());
        assertThat(payload.path("node_id").asText()).isEqualTo(NODE_ID.toString());
        assertThat(payload.path("challenge_id").asText()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(payload.has("student_id")).isFalse();
        assertThat(payload.path("published_by").asText()).isEqualTo(PROFESSOR_ID.toString());
        assertThat(payload.path("published_at").asText()).isEqualTo(FIXED_NOW.toString());
        assertThat(payload.path("attempt_ids")).hasSize(2);
    }

    @Test
    @DisplayName("Publishes only the requested student when student_id is provided")
    void publishesSingleStudent() {
        AttemptEntity studentA = saveAttempt(STUDENT_A, NODE_ID, AttemptStatus.COMPLETED);
        AttemptEntity studentB = saveAttempt(STUDENT_B, NODE_ID, AttemptStatus.COMPLETED);

        PublishAttemptResultsResponse response = service.publish(
                PROFESSOR, PROFESSOR_ROLES, COURSE_ID, NODE_ID, CHALLENGE_ID,
                new PublishAttemptResultsRequest(STUDENT_A, "Individual release"));

        assertThat(response.studentId()).isEqualTo(STUDENT_A);
        assertThat(response.publishedAttempts()).isEqualTo(1);
        assertThat(attemptRepository.findById(studentA.getId()).orElseThrow().getResultsPublishedAt())
                .isEqualTo(FIXED_NOW);
        assertThat(attemptRepository.findById(studentB.getId()).orElseThrow().getResultsPublishedAt())
                .isNull();
    }

    @Test
    @DisplayName("Second publication call is idempotent: returns 0 and emits no outbox event")
    void secondCallIsIdempotentWithoutOutboxEvent() {
        saveAttempt(STUDENT_A, NODE_ID, AttemptStatus.COMPLETED);

        PublishAttemptResultsResponse first = service.publish(
                PROFESSOR, PROFESSOR_ROLES, COURSE_ID, NODE_ID, CHALLENGE_ID, null);
        long eventsAfterFirst = countResultsPublishedEvents();

        PublishAttemptResultsResponse second = service.publish(
                PROFESSOR, PROFESSOR_ROLES, COURSE_ID, NODE_ID, CHALLENGE_ID, null);

        assertThat(first.publishedAttempts()).isEqualTo(1);
        assertThat(second.publishedAttempts()).isZero();
        assertThat(countResultsPublishedEvents()).isEqualTo(eventsAfterFirst);
    }

    @Test
    @DisplayName("Does not touch PENDING_MANUAL or open attempts")
    void ignoresPendingManualAndOpenAttempts() {
        AttemptEntity pendingManual = saveAttempt(STUDENT_A, NODE_ID, AttemptStatus.PENDING_MANUAL);
        AttemptEntity started = saveAttempt(STUDENT_B, NODE_ID, AttemptStatus.STARTED);
        AttemptEntity submitted = saveAttempt(UUID.randomUUID(), NODE_ID, AttemptStatus.SUBMITTED);

        PublishAttemptResultsResponse response = service.publish(
                PROFESSOR, PROFESSOR_ROLES, COURSE_ID, NODE_ID, CHALLENGE_ID, null);

        assertThat(response.publishedAttempts()).isZero();
        assertThat(countResultsPublishedEvents()).isZero();
        assertThat(attemptRepository.findById(pendingManual.getId()).orElseThrow().getResultsPublishedAt()).isNull();
        assertThat(attemptRepository.findById(started.getId()).orElseThrow().getResultsPublishedAt()).isNull();
        assertThat(attemptRepository.findById(submitted.getId()).orElseThrow().getResultsPublishedAt()).isNull();
        verify(accessPolicy).validateCourseAccess(
                PROFESSOR_ID, PROFESSOR_ROLES, TestOrganizations.TEST_ORGANIZATION, COURSE_ID);
    }

    private long countResultsPublishedEvents() {
        return outboxEventRepository.findAll().stream()
                .filter(event -> ChallengeEventTypes.CHALLENGE_RESULTS_PUBLISHED.equals(event.getEventType())
                        && CHALLENGE_ID.equals(event.getAggregateId()))
                .count();
    }

    private AttemptEntity saveAttempt(UUID studentId, UUID nodeId, AttemptStatus status) {
        UUID id = UUID.randomUUID();
        AttemptEntity entity = AttemptEntity.builder()
                .id(id)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(studentId)
                .courseId(COURSE_ID)
                .nodeId(nodeId)
                .challengeId(CHALLENGE_ID)
                .challengeVersionId(UUID.randomUUID())
                .status(status)
                .isExam(true)
                .correctionIdempotencyKey(id.toString())
                .build();
        return attemptRepository.saveAndFlush(entity);
    }
}
