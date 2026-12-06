package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.integration.GradeRectificationFact;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import ar.edu.utn.frc.tup.p4.shared.error.CourseServiceUnavailableException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.client.RestClientException;

/** Exercises the new event adapter through an isolated embedded broker. */
@SpringBootTest(classes = ChallengeEventKafkaIntegrationTest.ListenerApplication.class, properties = {
    "app.kafka.topic.practical-events=p6-incoming-facts",
    "app.kafka.consumer.practical-group-id=p6-new-incoming-facts-test",
    "spring.kafka.consumer.auto-offset-reset=earliest"
})
@EmbeddedKafka(partitions = 1, topics = {"p6-incoming-facts", "p6-incoming-facts.DLT"},
        bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ChallengeEventKafkaIntegrationTest {
    private static final String TOPIC = "p6-incoming-facts";
    private static final String DLT = TOPIC + ".DLT";
    private static final UUID EVENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID FINALIZATION_EVENT_ID = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID ATTEMPT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CHALLENGE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T12:00:00Z");
    private static final UUID RECTIFICATION_EVENT_ID = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");
    private static final UUID AUDIT_ID = UUID.fromString("21ad286b-2adc-4e32-931a-df5572b664c7");
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;
    @Autowired
    private DeadLetterObserver deadLetters;
    @MockitoBean
    private ContentConfirmation content;
    @MockitoBean
    private EventOrganizationGuard organizationGuard;
    @MockitoBean
    private ChallengeLifecycle lifecycle;
    @MockitoBean
    private AttemptFactTransitions transitions;
    @MockitoBean
    private AttemptGradeRectification rectifications;
    @MockitoBean
    private PracticalAttemptFactReader practicalFacts;
    @MockitoBean
    private TheoreticalAttemptFactReader theoreticalFacts;

    @Test
    void consumesContentAndPracticalAttemptEventsThroughTheRegisteredListener() throws Exception {
        when(practicalFacts.submittedAt(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(SUBMITTED_AT);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);

        kafkaTemplate.send(TOPIC, CHALLENGE_ID.toString(), contentEvent()).get(5, TimeUnit.SECONDS);
        kafkaTemplate.send(TOPIC, ATTEMPT_ID.toString(), finalizationEvent()).get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            verify(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
            verify(transitions).applyFinalization(
                    FINALIZATION_EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        });
    }

    @Test
    void deliversTheoreticalGradeRectificationsToTheRectificationUseCase() throws Exception {
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);

        kafkaTemplate.send(TOPIC, ATTEMPT_ID.toString(), rectificationEvent()).get(5, TimeUnit.SECONDS);

        ArgumentCaptor<GradeRectificationFact> fact = ArgumentCaptor.forClass(GradeRectificationFact.class);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                verify(rectifications).apply(eq(RECTIFICATION_EVENT_ID), fact.capture(),
                        eq(ChallengeType.THEORETICAL)));
        assertThat(fact.getValue()).satisfies(received -> {
            assertThat(received.attemptId()).isEqualTo(ATTEMPT_ID);
            assertThat(received.gradeRevision()).isEqualTo(2);
            assertThat(received.previousQuality()).isEqualByComparingTo("60");
            assertThat(received.quality()).isEqualByComparingTo("80.5");
            assertThat(received.auditId()).isEqualTo(AUDIT_ID.toString());
            assertThat(received.performedByUserId()).isEqualTo("docente-42");
            assertThat(received.rectifiedAt()).isEqualTo(Instant.parse("2026-10-19T15:10:00Z"));
        });
        assertThat(deadLetters.records).isEmpty();
    }

    @Test
    void parksPermanentContentFailureAndProcessesNextRecordOnSamePartition() throws Exception {
        when(practicalFacts.submittedAt(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(SUBMITTED_AT);
        doThrow(new UnprocessableChallengeEventException("Conflicting content"))
                .when(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);

        kafkaTemplate.send(TOPIC, CHALLENGE_ID.toString(), contentEvent()).get(5, TimeUnit.SECONDS);
        kafkaTemplate.send(TOPIC, CHALLENGE_ID.toString(), finalizationEvent()).get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(deadLetters.records).hasSize(1);
            verify(transitions).applyFinalization(
                    FINALIZATION_EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        });
        ConsumerRecord<String, String> parked = deadLetters.records.poll();
        assertThat(parked.topic()).isEqualTo(DLT);
        assertThat(parked.key()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(parked.value()).isEqualTo(contentEvent());
        verify(content, times(1)).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
    }

    @Test
    @DisplayName("Keeps retrying a failure that outlasts the former 3 s budget and applies the event when it recovers")
    void retriesTransientFailureLongerThanFormerBudgetAndThenProcessesIt() throws Exception {
        long recoversAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        doAnswer(invocation -> {
            if (System.nanoTime() < recoversAt) {
                // Only recognised transient failures retry without limit (04-H5).
                throw new DataAccessResourceFailureException("Database unavailable");
            }
            return null;
        }).when(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);

        kafkaTemplate.send(TOPIC, CHALLENGE_ID.toString(), contentEvent()).get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                verify(content, times(2)).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL));
        assertThat(deadLetters.records).isEmpty();
    }

    @Test
    @DisplayName("A Courses outage without cause keeps a rectification pending and applies it once Courses is back")
    void coursesOutageKeepsTheRectificationRetryingUntilCoursesRecovers() throws Exception {
        long recoversAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        doAnswer(invocation -> {
            if (System.nanoTime() < recoversAt) {
                // What a Courses provider throws during its cooldown: no cause attached.
                throw new CourseServiceUnavailableException();
            }
            return null;
        }).when(rectifications).apply(eq(RECTIFICATION_EVENT_ID), any(), eq(ChallengeType.THEORETICAL));
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);

        kafkaTemplate.send(TOPIC, ATTEMPT_ID.toString(), rectificationEvent()).get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() ->
                verify(rectifications, times(2)).apply(eq(RECTIFICATION_EVENT_ID), any(),
                        eq(ChallengeType.THEORETICAL)));
        assertThat(deadLetters.records).isEmpty();
    }

    /** Verifies that a practical ATTEMPT_FINALIZED event consumed via Kafka does not
     * escalate transient Gateway HTTP errors to the dead-letter topic (DLT), avoiding
     * toxic poisoning and keeping the attempt recoverable for background reconciliation.
     * @throws Exception when Kafka send or wait fails
     */
    @Test
    @DisplayName("Defers practical finalization without publishing to DLT when Gateway fails")
    void defersPracticalFinalizationWithoutDeadLetterWhenGatewayFails() throws Exception {
        when(practicalFacts.submittedAt(ATTEMPT_ID, ORGANIZATION_ID))
                .thenThrow(new RestClientException("503 Service Unavailable"));
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 1);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);

        kafkaTemplate.send(TOPIC, ATTEMPT_ID.toString(), finalizationEvent()).get(5, TimeUnit.SECONDS);

        await().pollDelay(Duration.ofMillis(500)).atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            verify(transitions, never()).applyFinalization(any(), any(), any(), any());
            assertThat(deadLetters.records).isEmpty();
        });
    }

    private String contentEvent() {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"PRACTICAL_CONTENT_PERSISTED\","
                + "\"event_version\":1,\"producer\":\"practical-challenge-service\","
                + "\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION + "\","
                + "\"payload\":{\"challenge_id\":\"" + CHALLENGE_ID + "\"}}";
    }

    private String rectificationEvent() {
        return "{\"event_id\":\"" + RECTIFICATION_EVENT_ID + "\","
                + "\"event_type\":\"CHALLENGE_GRADE_RECTIFIED\",\"event_version\":1,"
                + "\"organization_id\":\"" + ORGANIZATION_ID + "\","
                + "\"timestamp\":\"2026-10-19T15:10:01Z\",\"producer\":\"theoretical-challenge-service\","
                + "\"payload\":{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"grade_revision\":2,"
                + "\"previous_quality\":60.00,\"quality\":80.50,\"audit_id\":\"" + AUDIT_ID + "\","
                + "\"reason\":\"Se contemplo el punto 3\",\"performed_by_user_id\":\"docente-42\","
                + "\"rectified_at\":\"2026-10-19T15:10:00Z\"}}";
    }

    private String finalizationEvent() {
        return "{\"event_id\":\"" + FINALIZATION_EVENT_ID + "\",\"event_type\":\"ATTEMPT_FINALIZED\","
                + "\"event_version\":1,\"organization_id\":\"" + ORGANIZATION_ID + "\","
                + "\"producer\":\"practical-challenge-service\","
                + "\"payload\":{\"attempt_id\":\"" + ATTEMPT_ID + "\"}}";
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({PracticalContentConsumerConfig.class, ChallengeEventEnvelopes.class, ChallengeEventListener.class,
            DeadLetterObserver.class})
    static class ListenerApplication {
    }

    static class DeadLetterObserver {
        private final BlockingQueue<ConsumerRecord<String, String>> records = new LinkedBlockingQueue<>();

        @KafkaListener(id = "p6-dlt-observer", topics = DLT, groupId = "p6-dlt-observer-test")
        void receive(ConsumerRecord<String, String> record) {
            records.add(record);
        }
    }
}
