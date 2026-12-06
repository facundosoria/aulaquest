package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.exceptions.DeadLetterPublishException;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.impl.JpaProcessedEventRegistry;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

/**
 * Checks, over a real transaction, that the dedup row and the handling commit
 * or roll back together (review of PR #25, T7a).
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ChallengeEventConsumer.class, KafkaOrganizationResolver.class, CourseOrganizationGuard.class,
        JpaProcessedEventRegistry.class,
        ChallengeEventConsumerTransactionTest.MapperConfig.class})
class ChallengeEventConsumerTransactionTest {

    private static final String TOPIC = "challenges.events";
    private static final String VALID_ENVELOPE = "{\"event_id\":\"18c9d0e1-f2a3-4456-78bc-901234567890\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,\"timestamp\":\"2026-09-19T15:20:00Z\","
            + "\"producer\":\"tema-03-challenges-service\",\"organization_id\":\"" + TestOrganizations.ORGANIZATION_ID_VALUE
            + "\",\"payload\":{\"student_id\":\"alu-1\",\"course_id\":\"cur-1\","
            + "\"xp_ganada\":100}}";
    private static final String MALFORMED_PAYLOAD = "{\"event_id\":\"4b1e2c3d-0003-4a5b-8c6d-000000000003\","
            + "\"event_type\":\"CHALLENGE_COMPLETED\",\"event_version\":1,\"producer\":\"tema-03-challenges-service\","
            + "\"payload\":\"not-an-object\"}";

    /** Mapper able to read the Instant timestamp, as the production bean, and the meter registry. */
    @TestConfiguration
    static class MapperConfig {

        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper().registerModule(new JavaTimeModule());
        }

        // The consumer counts dropped records by cause (#372); @DataJpaTest has no Actuator registry
        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Autowired
    private ChallengeEventConsumer consumer;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private CourseOrganizationRepository courseOrganizationRepository;

    @MockitoBean
    private OrganizationStatusRepository organizationStatusRepository;

    @BeforeEach
    void seedCourseOwner() {
        when(organizationStatusRepository.isActive(TestOrganizations.ORGANIZATION_ID))
                .thenReturn(true);
        CourseOrganization course = new CourseOrganization();
        course.setCourseId("cur-1");
        course.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        courseOrganizationRepository.save(course);
    }

    @MockitoBean
    private DeadLetterPublisher deadLetterPublisher;

    @MockitoBean
    private IngestionRecorder ingestionRecorder;

    @MockitoBean
    private PracticeChallengeIngestor practiceChallengeIngestor;

    @AfterEach
    void cleanUp() {
        processedEventRepository.deleteAll();
        courseOrganizationRepository.deleteAll();
    }

    private static ConsumerRecord<String, String> record(String value) {
        return new ConsumerRecord<>(TOPIC, 0, 0L, "alu-1", value);
    }

    @Test
    @DisplayName("A handled event keeps its eventId, so the redelivery is discarded")
    void onChallengeEvent_handled_commitsDedupRow() {
        // WHEN
        consumer.onChallengeEvent(record(VALID_ENVELOPE));

        // THEN
        assertThat(processedEventRepository.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("If the DLT publish fails, the eventId is rolled back so the redelivery is handled again")
    void onChallengeEvent_dltFails_rollsBackDedupRow() {
        // GIVEN
        doThrow(new DeadLetterPublishException(TOPIC + ".DLT", new IllegalStateException("broker down")))
                .when(deadLetterPublisher).publish(anyString(), any(), anyString(), anyString());

        // WHEN / THEN
        assertThatThrownBy(() -> consumer.onChallengeEvent(record(MALFORMED_PAYLOAD)))
                .isInstanceOf(DeadLetterPublishException.class);
        assertThat(processedEventRepository.count()).isZero();
    }
}
