package ar.edu.utn.frc.tup.p4.attempts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventEnvelopes;
import ar.edu.utn.frc.tup.p4.attempts.events.ChallengeEventListener;
import ar.edu.utn.frc.tup.p4.attempts.events.EventOrganizationGuard;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.integration.TheoreticalAttemptFactReader;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptFactTransitions;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptGradeRectification;
import ar.edu.utn.frc.tup.p4.challenges.service.ChallengeLifecycle;
import ar.edu.utn.frc.tup.p4.challenges.service.ContentConfirmation;
import ar.edu.utn.frc.tup.p4.platform.config.PracticalContentConsumerConfig;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.error.MissingEventOrganizationException;
import ar.edu.utn.frc.tup.p4.shared.error.RetryableContentEventException;
import ar.edu.utn.frc.tup.p4.shared.error.UnprocessableChallengeEventException;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.test.utils.ContainerTestUtils;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Verifies dead-letter publishing when DLT topic has fewer partitions
 * than the source topic.
 *
 * <p>Validates that unprocessable events arriving on partitions whose index
 * exceeds the DLT partition count are parked without blocking the consumer.</p>
 */
@SpringBootTest(classes = ChallengeEventDltPartitionKafkaIntegrationTest.ListenerApplication.class, properties = {
    "app.kafka.topic.practical-events=p6-partition-test-facts",
    "app.kafka.consumer.practical-group-id=p6-dlt-fewer-partitions-test",
    "spring.kafka.consumer.auto-offset-reset=earliest",
    "app.kafka.consumer.content-retry.max-attempts=1"
})
@EmbeddedKafka(bootstrapServersProperty = "spring.kafka.bootstrap-servers")
class ChallengeEventDltPartitionKafkaIntegrationTest {

    /** Multi-partition source topic consumed by practical content listener. */
    private static final String TOPIC = "p6-partition-test-facts";

    /** Single-partition dead-letter destination topic. */
    private static final String DLT = TOPIC + ".DLT";

    /** Event identifier for the unprocessable practical content event. */
    private static final UUID EVENT_ID = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    /** Event identifier for the subsequent valid attempt finalization event. */
    private static final UUID FINALIZATION_EVENT_ID = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");

    /** Fixed attempt identifier used in test events. */
    private static final UUID ATTEMPT_ID = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    /** Fixed challenge identifier used in test events. */
    private static final UUID CHALLENGE_ID = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");

    /** Submission instant returned by the mocked attempt fact reader. */
    private static final Instant SUBMITTED_AT = Instant.parse("2026-09-27T12:00:00Z");

    /** Organization owning the attempt and its event. */
    private static final UUID ORGANIZATION_ID = TestOrganizations.TEST_ORGANIZATION;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    private DeadLetterObserver deadLetters;

    @Autowired
    private MeterRegistry meters;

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

    /** Verifies that an unprocessable record on partition 1 is parked to DLT
     * and partition 1 continues processing subsequent records.
     *
     * <p>The source topic has 2 partitions while the DLT has 1 partition.
     * When partition 1 receives a failure, dynamic partition routing (-1)
     * routes the message to DLT partition 0, allowing the consumer to commit
     * and process subsequent records on partition 1.</p>
     *
     * @throws Exception if sending or awaiting fails
     */
    @Test
    @DisplayName("Parks record in DLT and continues processing when DLT has fewer partitions than source topic")
    void parksRecordInDltAndContinuesProcessingWhenDltHasFewerPartitionsThanSourceTopic() throws Exception {
        when(practicalFacts.submittedAt(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(SUBMITTED_AT);
        doThrow(new UnprocessableChallengeEventException("Conflicting content"))
                .when(content).record(EVENT_ID, CHALLENGE_ID, ChallengeType.PRACTICAL);

        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 2);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);

        // Partition 1 does not exist on DLT (DLT only has partition 0)
        kafkaTemplate.send(new ProducerRecord<>(TOPIC, 1, CHALLENGE_ID.toString(), contentEvent()))
                .get(5, TimeUnit.SECONDS);
        kafkaTemplate.send(new ProducerRecord<>(TOPIC, 1, ATTEMPT_ID.toString(), finalizationEvent()))
                .get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            assertThat(deadLetters.records).hasSize(1);
            verify(transitions).applyFinalization(
                    FINALIZATION_EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        });

        ConsumerRecord<String, String> parked = deadLetters.records.poll();
        assertThat(parked).isNotNull();
        assertThat(parked.topic()).isEqualTo(DLT);
        assertThat(parked.partition()).isEqualTo(0);
        assertThat(parked.key()).isEqualTo(CHALLENGE_ID.toString());
        assertThat(parked.value()).isEqualTo(contentEvent());
    }

    @Test
    @DisplayName("Retries an event without organization before publishing it to the dead-letter topic")
    void retriesAnEventWithoutOrganizationBeforeDeadLettering() throws Exception {
        doThrow(new MissingEventOrganizationException("Event organization_id is missing"))
                .when(organizationGuard).requireChallenge(any(), eq(CHALLENGE_ID));

        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 2);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);
        kafkaTemplate.send(new ProducerRecord<>(TOPIC, 1, CHALLENGE_ID.toString(), contentEvent()))
                .get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(deadLetters.records).hasSize(1);
            verify(organizationGuard, times(4)).requireChallenge(any(), eq(CHALLENGE_ID));
        });
        verifyNoInteractions(content, lifecycle);

        ConsumerRecord<String, String> parked = deadLetters.records.poll();
        assertThat(parked).isNotNull();
        assertThat(parked.topic()).isEqualTo(DLT);
        assertThat(parked.value()).isEqualTo(contentEvent());
    }

    /** A content event whose publication keeps failing, as the rollback-only publication did, is parked
     * once its bounded retries are spent, and the next record on the same partition is processed.
     *
     * @throws Exception if sending or awaiting fails
     */
    @Test
    @DisplayName("Parks a content event that keeps failing after its bounded retries and keeps the partition moving")
    void parksAContentEventThatKeepsFailingAndProcessesTheNextRecordOnItsPartition() throws Exception {
        when(practicalFacts.submittedAt(ATTEMPT_ID, ORGANIZATION_ID)).thenReturn(SUBMITTED_AT);
        doThrow(new UnexpectedRollbackException(
                "Transaction silently rolled back because it has been marked as rollback-only"))
                .when(lifecycle).publishConfirmedDraft(CHALLENGE_ID);
        double parkedBefore = parked("retries-exhausted");

        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("practical-content"), 2);
        ContainerTestUtils.waitForAssignment(listenerRegistry.getListenerContainer("p6-dlt-observer"), 1);
        kafkaTemplate.send(new ProducerRecord<>(TOPIC, 1, CHALLENGE_ID.toString(), contentEvent()))
                .get(5, TimeUnit.SECONDS);
        kafkaTemplate.send(new ProducerRecord<>(TOPIC, 1, ATTEMPT_ID.toString(), finalizationEvent()))
                .get(5, TimeUnit.SECONDS);

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            assertThat(deadLetters.records).hasSize(1);
            verify(transitions).applyFinalization(
                    FINALIZATION_EVENT_ID, ATTEMPT_ID, SUBMITTED_AT, ChallengeType.PRACTICAL);
        });
        // The first delivery plus the one configured retry.
        verify(lifecycle, times(2)).publishConfirmedDraft(CHALLENGE_ID);
        assertThat(parked("retries-exhausted")).isEqualTo(parkedBefore + 1);

        ConsumerRecord<String, String> parked = deadLetters.records.poll();
        assertThat(parked).isNotNull();
        assertThat(parked.value()).isEqualTo(contentEvent());
        Header cause = parked.headers().lastHeader(KafkaHeaders.DLT_EXCEPTION_CAUSE_FQCN);
        assertThat(new String(cause.value(), StandardCharsets.UTF_8))
                .isEqualTo(RetryableContentEventException.class.getName());
    }

    private double parked(String reason) {
        Counter counter = meters.find("challenge.events.parked").tag("reason", reason).counter();
        return counter == null ? 0 : counter.count();
    }

    /** Builds a serialized PRACTICAL_CONTENT_PERSISTED domain event payload.
     *
     * @return JSON payload string
     */
    private String contentEvent() {
        return "{\"event_id\":\"" + EVENT_ID + "\",\"event_type\":\"PRACTICAL_CONTENT_PERSISTED\","
                + "\"event_version\":1,\"producer\":\"practical-challenge-service\","
                + "\"organization_id\":\"" + TestOrganizations.TEST_ORGANIZATION + "\","
                + "\"payload\":{\"challenge_id\":\"" + CHALLENGE_ID + "\"}}";
    }

    /** Builds a serialized ATTEMPT_FINALIZED domain event payload.
     *
     * @return JSON payload string
     */
    private String finalizationEvent() {
        return "{\"event_id\":\"" + FINALIZATION_EVENT_ID + "\",\"event_type\":\"ATTEMPT_FINALIZED\","
                + "\"event_version\":1,\"organization_id\":\"" + ORGANIZATION_ID + "\","
                + "\"producer\":\"practical-challenge-service\","
                + "\"payload\":{\"attempt_id\":\"" + ATTEMPT_ID + "\"}}";
    }

    /** Minimal Spring context bootstrap declaring topics with mismatched
     * partition counts.
     */
    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({PracticalContentConsumerConfig.class, ChallengeEventEnvelopes.class, ChallengeEventListener.class,
            DeadLetterObserver.class})
    static class ListenerApplication {

        /** Defines the source topic with 2 partitions.
         *
         * @return source topic bean definition
         */
        @Bean
        NewTopic sourceTopic() {
            return TopicBuilder.name(TOPIC).partitions(2).replicas(1).build();
        }

        /** Defines the DLT destination topic with 1 partition.
         *
         * @return DLT topic bean definition
         */
        @Bean
        NewTopic dltTopic() {
            return TopicBuilder.name(DLT).partitions(1).replicas(1).build();
        }
    }

    /** Observes messages delivered to the DLT topic for test assertions. */
    static class DeadLetterObserver {

        /** In-memory queue capturing records sent to the dead-letter topic. */
        private final BlockingQueue<ConsumerRecord<String, String>> records = new LinkedBlockingQueue<>();

        /** Consumes records from the dead-letter topic into the queue.
         *
         * @param record consumed Kafka record
         */
        @KafkaListener(id = "p6-dlt-observer", topics = DLT, groupId = "p6-dlt-fewer-partitions-observer-test")
        void receive(ConsumerRecord<String, String> record) {
            records.add(record);
        }
    }
}
