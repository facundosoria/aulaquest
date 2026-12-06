package ar.edu.utn.frc.tup.p4.consumers;

import ar.edu.utn.frc.tup.p4.events.KafkaEventWire;
import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationProjectionService;
import ar.edu.utn.frc.tup.p4.support.KafkaInboxTestExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class CalibrationEventConsumerTest {

    private static final String ACTIVATED = """
            {"event_id":"%s","event_type":"CALIBRATION_ACTIVATED","event_version":1,
             "timestamp":"2026-10-20T19:22:11Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
             "payload":{"scope":"%s","course_id":"%s","occurred_at":"2026-10-20T19:22:11.984Z",
             "challenge_id":null,"activation_id":"%s","calibration_run_id":"%s"}}
            """;

    private static final String SUSPENDED = """
            {"event_id":"%s","event_type":"CALIBRATION_SUSPENDED","event_version":1,
             "timestamp":"2026-10-21T10:00:00Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
             "payload":{"activation_id":"%s","course_id":"%s","scope":"%s",
             "reason_code":"NEW_GOLDEN_SET_VERSION","occurred_at":"2026-10-21T10:00:00Z"}}
            """;

    @Mock
    private CalibrationProjectionService projection;

    private CalibrationEventConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new CalibrationEventConsumer(new KafkaEventWire(), projection,
                KafkaInboxTestExecutor.executingEffects());
    }

    @Test
    void projectsAnActivatedCourseCalibration() {
        UUID eventId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID activationId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();

        consumer.consume(ACTIVATED.formatted(eventId, "COURSE", cohortId, activationId, runId));

        verify(projection).activated(eventId, cohortId, activationId,
                Instant.parse("2026-10-20T19:22:11.984Z"));
    }

    @Test
    void rejectsACalibrationEventWithoutOrganizationInsteadOfAssumingOne() {
        String message = ACTIVATED.formatted(UUID.randomUUID(), "COURSE", UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID())
                .replace("\"organization_id\":\"00000000-0000-4000-8000-0000000000a1\",", "");

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
        verifyNoInteractions(projection);
    }

    @Test
    void ignoresAnActivationScopedToASection() {
        consumer.consume(ACTIVATED.formatted(
                UUID.randomUUID(), "SECTION", UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(projection);
    }

    @Test
    void projectsASuspendedCourseCalibration() {
        UUID eventId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID activationId = UUID.randomUUID();

        consumer.consume(SUSPENDED.formatted(eventId, activationId, cohortId, "COURSE"));

        verify(projection).suspended(eventId, cohortId, activationId,
                Instant.parse("2026-10-21T10:00:00Z"));
    }

    @Test
    void anApprovedRunDoesNotChangeTheProjection() {
        consumer.consume("""
                {"event_id":"%s","event_type":"CALIBRATION_APPROVED","event_version":1,
                 "timestamp":"2026-10-20T18:45:12Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"calibration_run_id":"%s","course_id":"%s","deviation_metric":0.12,
                 "dimension_deviations":{"clarity":0.1},"occurred_at":"2026-10-20T18:45:12Z"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(projection);
    }

    @Test
    void anOutOfToleranceRunDoesNotChangeTheProjection() {
        consumer.consume("""
                {"event_id":"%s","event_type":"CALIBRATION_OUT_OF_TOLERANCE","event_version":1,
                 "timestamp":"2026-10-20T18:45:12Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"calibration_run_id":"%s","course_id":"%s","deviation_metric":0.9,
                 "dimension_deviations":{},"occurred_at":"2026-10-20T18:45:12Z"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(projection);
    }

    @Test
    void aFailedRunHasNoOccurredAtAndStillDoesNotReachTheProjection() {
        consumer.consume("""
                {"event_id":"%s","event_type":"CALIBRATION_RUN_FAILED","event_version":1,
                 "timestamp":"2026-10-20T18:45:12Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"calibration_run_id":"%s","course_id":"%s","reason":"MODEL_TIMEOUT",
                 "failed_at":"2026-10-20T18:45:12Z"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(projection);
    }

    @Test
    void ignoresAnotherLlmEventWithoutGoingToTheDeadLetterTopic() {
        consumer.consume("""
                {"event_id":"%s","event_type":"SCORE_CALCULATED","event_version":1,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"attempt_id":"%s","score":87.5}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(projection);
    }

    @Test
    void ignoresTheLegacyCalibrationPassedEvent() {
        consumer.consume("""
                {"event_id":"%s","event_type":"CALIBRATION_PASSED","event_version":1,
                 "timestamp":"2026-10-05T12:00:00Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"course_cohort_id":"%s","state":"PASSED"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID()));

        verifyNoInteractions(projection);
    }

    @Test
    void rejectsAnActivationWithoutActivationId() {
        String message = """
                {"event_id":"%s","event_type":"CALIBRATION_ACTIVATED","event_version":1,
                 "timestamp":"2026-10-20T19:22:11Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"scope":"COURSE","course_id":"%s","occurred_at":"2026-10-20T19:22:11Z",
                 "activation_id":null,"calibration_run_id":"%s"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
        verifyNoInteractions(projection);
    }

    @Test
    void rejectsMalformedEvent() {
        assertThrows(IllegalArgumentException.class, () -> consumer.consume("not-json"));
        verifyNoInteractions(projection);
    }

    @Test
    void rejectsUnsupportedEventVersion() {
        String message = """
                {"event_id":"%s","event_type":"CALIBRATION_ACTIVATED","event_version":2,
                 "timestamp":"2026-10-20T19:22:11Z","producer":"tema-07-llm-service","organization_id":"00000000-0000-4000-8000-0000000000a1",
                 "payload":{"scope":"COURSE","course_id":"%s","occurred_at":"2026-10-20T19:22:11Z",
                 "activation_id":"%s","calibration_run_id":"%s"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());

        assertThrows(IllegalArgumentException.class, () -> consumer.consume(message));
        verifyNoInteractions(projection);
    }
}
