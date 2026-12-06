package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The messages of the practical challenges contract (tpi-practical-challenge#337)
 * through the real challenges.events consumer, producer routing and ingestion
 * with the prod profile settings: what the data monitor does with each one.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Practical challenges (T05) contract: ingestion from challenges.events")
class PracticeChallengeContractTest {

    private static final String TOPIC = "challenges.events";

    private static final String ORGANIZATION = "450e6922-983f-442c-b468-c0adb38dde85";

    private static final String ATTEMPT = "7c1d2e3f-4a5b-4c6d-8e9f-0a1b2c3d4e5f";

    // The event types of the prod profile, as agreed in #337.
    private static final Set<String> AGREED_TYPES =
            Set.of("ATTEMPT_FINALIZED", "CHALLENGE_CORRECTED", "PRACTICAL_CONTENT_PERSISTED");

    @Mock
    private OrganizationStatusRepository organizationStatusRepository;

    @Mock
    private CourseOrganizationGuard courseOrganizationGuard;

    @Mock
    private ProcessedEventRegistry processedEventRegistry;

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionRecorder ingestionRecorder;

    private final SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();

    private ChallengeEventConsumer consumer;

    @BeforeEach
    void setUp() {
        lenient().when(organizationStatusRepository.isActive(UUID.fromString(ORGANIZATION))).thenReturn(true);
        lenient().when(courseOrganizationGuard.matchesKnownCourse(any(), any(UUID.class))).thenReturn(true);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        KafkaOrganizationResolver resolver = new KafkaOrganizationResolver(organizationStatusRepository);
        RawEnvelopeIngestor ingestor = new RawEnvelopeIngestor(objectMapper, resolver, courseOrganizationGuard,
                processedEventRegistry, deadLetterPublisher, ingestionRecorder, meterRegistry);
        consumer = new ChallengeEventConsumer(objectMapper, resolver, courseOrganizationGuard,
                processedEventRegistry, deadLetterPublisher, ingestionRecorder,
                new PracticeChallengeIngestor(ingestor, true, AGREED_TYPES, meterRegistry), meterRegistry);
    }

    // Envelope as practice-service publishes it from develop, payload as #337 describes it.
    private static String envelope(String eventType, boolean withOrganization) {
        return "{\"event_id\":\"" + UUID.randomUUID() + "\",\"event_type\":\"" + eventType + "\","
                + "\"event_version\":1,\"timestamp\":\"2026-11-01T21:00:00Z\","
                + "\"producer\":\"tema-05-practical-challenge-service\","
                + (withOrganization ? "\"organization_id\":\"" + ORGANIZATION + "\"," : "")
                + "\"payload\":{\"attempt_id\":\"" + ATTEMPT + "\",\"submitted_at\":\"2026-11-01T20:59:00Z\","
                + "\"course_id\":\"21a38868-1450-4c04-b31a-718eeea6d87f\",\"course_cohort_id\":null,"
                + "\"student_id\":\"982ece9f-5011-4665-9fa1-61f26b76d86a\","
                + "\"challenge_id\":\"672748ff-a831-4256-9d37-dbe86fdec35e\","
                + "\"deadline\":\"2026-11-02T03:00:00Z\",\"is_late\":false}}";
    }

    // The outbox of practice-service carries the organization as a Kafka header too.
    private static ConsumerRecord<String, String> record(String value, boolean organizationHeader) {
        ConsumerRecord<String, String> record = new ConsumerRecord<>(TOPIC, 0, 0L, ATTEMPT, value);
        if (organizationHeader) {
            record.headers().add("organization_id", ORGANIZATION.getBytes(StandardCharsets.UTF_8));
        }
        return record;
    }

    @ParameterizedTest
    @ValueSource(strings = {"ATTEMPT_FINALIZED", "CHALLENGE_CORRECTED", "PRACTICAL_CONTENT_PERSISTED"})
    @DisplayName("An agreed T05 event with its organization is stored as processed for T05, not T03")
    void onChallengeEvent_agreedType_isProcessedForT05(String eventType) {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);

        // WHEN
        consumer.onChallengeEvent(record(envelope(eventType, true), true));

        // THEN
        verify(processedEventRegistry).shouldProcess(eq(UUID.fromString(ORGANIZATION)), anyString(), eq(eventType),
                eq(TOPIC), eq(PracticeChallengeIngestor.CONSUMER_NAME));
        verify(ingestionRecorder).record(eq(PracticeChallengeIngestor.SOURCE_TEAM), eq(TOPIC), any(),
                eq(IngestionOutcome.PROCESSED));
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("CHALLENGE_GRADE_RECTIFIED, outside the agreed list, is neither stored nor an error")
    void onChallengeEvent_gradeRectified_isDroppedWithoutError() {
        // WHEN
        consumer.onChallengeEvent(record(envelope("CHALLENGE_GRADE_RECTIFIED", true), true));

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
    }

    // contratos-kafka v12: organization_id is mandatory in a tenant event. T05
    // is filtered by type, so an invalid record may carry a submission: it
    // never goes to the DLT of practice-service, it is only counted as dropped.
    @Test
    @DisplayName("An agreed T05 event without organization is dropped by cause, never dead-lettered")
    void onChallengeEvent_withoutOrganization_isDroppedAsOrganizationMismatch() {
        // WHEN
        consumer.onChallengeEvent(record(envelope("ATTEMPT_FINALIZED", false), false));

        // THEN
        assertThat(meterRegistry.get(RawEnvelopeIngestor.DROPPED_METRIC).tag("source", "T05")
                .tag("reason", "organization_mismatch").counter().count()).isEqualTo(1.0);
        assertThat(meterRegistry.find(RawEnvelopeIngestor.DROPPED_METRIC).tag("source", "T05")
                .tag("reason", "unreadable").counter()).isNull();
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
    }

    @Test
    @DisplayName("An organization mismatch of a T05 event logs its cause and never calls it unreadable")
    void onChallengeEvent_withoutOrganization_logsTheCause() {
        // GIVEN
        Logger logger = (Logger) LoggerFactory.getLogger(RawEnvelopeIngestor.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);

        try {
            // WHEN
            consumer.onChallengeEvent(record(envelope("ATTEMPT_FINALIZED", false), false));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        // THEN
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage())
                    .contains("organization mismatch: Event has no organization")
                    .doesNotContain("unreadable");
        });
    }
}
