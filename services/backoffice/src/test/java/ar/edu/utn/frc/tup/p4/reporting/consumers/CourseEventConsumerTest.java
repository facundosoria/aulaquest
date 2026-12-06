package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNameResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.CourseAuditNames;
import ar.edu.utn.frc.tup.p4.reporting.configs.CourseAuditProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.SurveyIngestionProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.ingestion.IngestionFailureReason;
import ar.edu.utn.frc.tup.p4.reporting.entities.SurveyDimension;
import ar.edu.utn.frc.tup.p4.reporting.services.DeadLetterPublisher;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.IngestionRecorder;
import ar.edu.utn.frc.tup.p4.reporting.services.ProcessedEventRegistry;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchived;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchivedParseResult;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortArchivedParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CohortOutcomeIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEvent;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditEventParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.CourseAuditParseResult;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyAnswered;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveyIngestionService;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySubmittedParser;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySummaryClosed;
import ar.edu.utn.frc.tup.p4.reporting.services.ingestion.SurveySummaryClosedParser;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.NpsCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.kpi.SurveyCsatCounts;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjectionOutcome;
import ar.edu.utn.frc.tup.p4.reporting.services.projection.CourseAuditProjector;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("Course event consumer")
class CourseEventConsumerTest {

    /** Source team recorded by this consumer. */
    private static final String SOURCE_TEAM = "T02";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final String TOPIC = "courses.events";
    private static final String CONSUMER_NAME = "courses-lifecycle-consumer";
    private static final String ROSTER_UPDATED_ENVELOPE = "{"
            + "\"event_id\":\"29d0e1f2-a3b4-4567-89cd-012345678901\",\"event_type\":\"ROSTER_UPDATED\","
            + "\"event_version\":1,\"timestamp\":\"2026-09-19T15:25:00Z\",\"producer\":\"tema-02-cursos\","
            + "\"payload\":{\"course_id\":\"cur-2026-2w2\",\"action\":\"ENROLL\",\"student_id\":\"alu-9843\"}}";
    private static final String SURVEY_SUMMARY_CLOSED_ENVELOPE = "{"
            + "\"event_id\":\"5c2d3e4f-b5a6-4789-91ef-234567890123\",\"event_type\":\"SURVEY_SUMMARY_CLOSED\","
            + "\"event_version\":1,\"timestamp\":\"2026-12-01T03:00:00Z\",\"producer\":\"tema-02-cursos\","
            + "\"organization_id\":\"00000000-0000-0000-0000-000000000001\","
            + "\"payload\":{\"course_id\":\"cur-2026-2w2\",\"eligible_students\":40,\"submissions\":31,"
            + "\"csat\":{\"distribution\":{\"1\":1,\"2\":2,\"3\":5,\"4\":12,\"5\":8},\"abstentions\":3},"
            + "\"nps\":{\"distribution\":{\"1\":0,\"2\":0,\"3\":1,\"4\":0,\"5\":1,\"6\":4,\"7\":4,\"8\":6,\"9\":8,\"10\":7}}}}";
    private static final String COHORT_ARCHIVED_ENVELOPE = "{"
            + "\"event_id\":\"6d3e4f50-c6b7-4890-a2f0-345678901234\",\"event_type\":\"COURSE_COHORT_ARCHIVED\","
            + "\"event_version\":1,\"timestamp\":\"2026-12-01T03:00:00Z\",\"producer\":\"tema-02-cursos\","
            + "\"organization_id\":\"00000000-0000-0000-0000-000000000001\","
            + "\"payload\":{\"course_cohort_id\":\"cur-2026-2w2\",\"course_base_id\":\"base-1\","
            + "\"user_ids\":[],\"archived_at\":\"2026-12-01T03:00:00Z\","
            + "\"final_academic_status_counts\":{\"PROMOTED\":20,\"DROPPED_OUT\":1},\"validated_enrollments\":21}}";
    private static final String SURVEY_SUBMITTED_ENVELOPE = "{"
            + "\"event_id\":\"3ae1f2a3-b4c5-4678-90de-123456789012\",\"event_type\":\"SURVEY_SUBMITTED\","
            + "\"event_version\":1,\"timestamp\":\"2026-09-19T15:30:00Z\",\"producer\":\"tema-02-cursos\","
            + "\"payload\":{\"course_id\":\"cur-2026-2w2\",\"dimension\":\"COURSE\",\"stars\":5}}";
    private static final String CATALOG_ENVELOPE = "{"
            + "\"event_id\":\"5c2f3a4b-c5d6-4789-a1ef-234567890123\",\"event_type\":\"PARAMETER_CATALOG_DECLARED\","
            + "\"event_version\":1,\"timestamp\":\"2026-10-23T12:00:00Z\",\"producer\":\"tema-02-cursos\","
            + "\"payload\":{\"owner_microservice\":\"T02_COURSES\",\"catalog_version\":1,\"parameters\":[]}}";
    private static final String MALFORMED_ENVELOPE = "{ not a json }";
    private static final String MISSING_EVENT_TYPE = "{\"event_id\":\"4b1e2c3d-0004-4a5b-8c6d-000000000004\",\"payload\":{}}";
    private static final String MISSING_EVENT_ID = "{\"event_type\":\"ROSTER_UPDATED\",\"payload\":{}}";

    @Mock
    private ProcessedEventRegistry processedEventRegistry;

    @Mock
    private KafkaOrganizationResolver organizationResolver;

    @Mock
    private CourseOrganizationGuard courseOrganizationGuard;

    /** Real identity validation keeps orchestration regressions on the contract path. */
    @Spy
    private CourseEventIdentityResolver courseEventIdentityResolver = new CourseEventIdentityResolver();

    @Mock
    private DeadLetterPublisher deadLetterPublisher;

    @Mock
    private IngestionRecorder ingestionRecorder;

    @Mock
    private SurveySubmittedParser surveyParser;

    @Mock
    private SurveySummaryClosedParser surveySummaryClosedParser;

    @Mock
    private CohortArchivedParser cohortArchivedParser;

    @Mock
    private CohortOutcomeIngestionService cohortOutcomeIngestion;

    @Mock
    private SurveyIngestionService surveyIngestion;

    @Mock
    private SurveyIngestionProperties surveyIngestionProperties;

    /** Parser isolated from consumer orchestration. */
    @Mock
    private CourseAuditEventParser courseAuditParser;

    /** Transactional audit projection boundary. */
    @Mock
    private CourseAuditProjector courseAuditProjector;

    /** Independent audit switch, disabled for legacy consumer tests. */
    @Mock
    private CourseAuditProperties courseAuditProperties;

    /** Codec dependency with deterministic JSON fixture stubs. */
    @Mock
    private ObjectMapper objectMapper;

    /** Best-effort directory boundary before transaction entry. */
    @Mock
    private CourseAuditNameResolver courseAuditNameResolver;

    /** Explicit listener transaction boundary. */
    @Mock
    private TransactionTemplate transactionTemplate;

    /** Real in-memory Micrometer registry verifying isolated audit counters. */
    @Spy
    private MeterRegistry meterRegistry = new SimpleMeterRegistry();

    /** Listener with every collaborator injected as a Mockito mock. */
    @InjectMocks
    private CourseEventConsumer courseEventConsumer;

    /** Configures trusted organization and deterministic codec responses.
     * @throws JsonProcessingException if codec stubbing fails
     */
    @BeforeEach
    void setUp() throws JsonProcessingException {
        lenient().doAnswer(invocation -> {
            Consumer<TransactionStatus> callback = invocation.getArgument(0);
            TransactionSynchronizationManager.setActualTransactionActive(true);
            try {
                callback.accept(null);
            } finally {
                TransactionSynchronizationManager.setActualTransactionActive(false);
            }
            return null;
        }).when(transactionTemplate).executeWithoutResult(any());
        lenient().when(objectMapper.readTree(anyString()))
                .thenAnswer(invocation -> OBJECT_MAPPER.readTree(invocation.getArgument(0, String.class)));
        lenient().when(objectMapper.constructType(any(TypeReference.class)))
                .thenAnswer(invocation -> OBJECT_MAPPER.constructType(invocation.getArgument(0, TypeReference.class)));
        lenient().when(objectMapper.treeToValue(any(JsonNode.class), any(JavaType.class)))
                .thenAnswer(invocation -> OBJECT_MAPPER.treeToValue(invocation.getArgument(0, JsonNode.class),
                        invocation.getArgument(1, JavaType.class)));
        lenient().when(organizationResolver.resolve(any(), any()))
                .thenReturn(TestOrganizations.ORGANIZATION_ID);
        lenient().when(courseOrganizationGuard.registerCourse(anyString(), any(UUID.class))).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return true;
        });
    }

    private ConsumerRecord<String, String> record(String key, String value) {
        return new ConsumerRecord<>(TOPIC, 0, 0L, key, value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"STUDENT_ENROLLED", "STUDENT_UNENROLLED"})
    @DisplayName("Enrollment ingestion registers only the payload cohort and retains the enrollment key")
    void onCourseEvent_enrollmentKeyDiffersFromCohort_registersOnlyCohort(String eventType)
            throws JsonProcessingException {
        // GIVEN
        String enrollmentId = "02f49488-634e-461b-b986-de4127583823";
        String cohortId = "ae5f644b-d588-4ccc-bf8a-306a198f3632";
        ConsumerRecord<String, String> enrollment = enrollmentRecord(eventType, enrollmentId, cohortId);
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);

        // WHEN
        courseEventConsumer.onCourseEvent(enrollment);

        // THEN
        verify(courseOrganizationGuard).registerCourse(cohortId, TestOrganizations.ORGANIZATION_ID);
        verify(courseOrganizationGuard, never()).registerCourse(eq(enrollmentId), any());
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verifyNoInteractions(deadLetterPublisher);
        assertThat(enrollment.key()).isEqualTo(enrollmentId);
    }

    @Test
    @DisplayName("An enrollment with a mismatched partition key is dead-lettered before ownership or deduplication")
    void onCourseEvent_wrongEnrollmentKey_rejectsBeforeOwnership() throws JsonProcessingException {
        // GIVEN
        ConsumerRecord<String, String> enrollment = enrollmentRecord("STUDENT_ENROLLED", "enrollment-1", "cohort-1");
        ConsumerRecord<String, String> mismatched = record("different-enrollment", enrollment.value());

        // WHEN
        courseEventConsumer.onCourseEvent(mismatched);

        // THEN
        verifyNoInteractions(courseOrganizationGuard, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(mismatched.key()), eq(mismatched.value()), anyString());
        verify(ingestionRecorder).recordFailure(argThat(failure -> failure.deadLettered()
                && failure.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "\"\"", "\" \"", "123", "true", "[]", "{}"})
    @DisplayName("Malformed enrollment cohort fields are rejected without registering their partition key")
    void onCourseEvent_invalidEnrollmentCohort_rejectsBeforeOwnership(String cohortJson)
            throws JsonProcessingException {
        // GIVEN
        ConsumerRecord<String, String> enrollment = enrollmentRecord("STUDENT_ENROLLED", "enrollment-1", "cohort-1");
        ObjectNode value = (ObjectNode) OBJECT_MAPPER.readTree(enrollment.value());
        ((ObjectNode) value.get("payload")).set("course_cohort_id", OBJECT_MAPPER.readTree(cohortJson));
        ConsumerRecord<String, String> invalid = record(enrollment.key(), value.toString());

        // WHEN
        courseEventConsumer.onCourseEvent(invalid);

        // THEN
        verifyNoInteractions(courseOrganizationGuard, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(invalid.key()), eq(invalid.value()), anyString());
        verify(ingestionRecorder).recordFailure(argThat(failure -> failure.deadLettered()
                && failure.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"different-cohort\"", "123", "true", "null", "\"\"", "[]", "{}"})
    @DisplayName("A conflicting projection-priority alias cannot register ownership before rejection")
    void onCourseEvent_conflictingEnrollmentAlias_rejectsBeforeOwnership(String aliasJson)
            throws JsonProcessingException {
        // GIVEN
        ConsumerRecord<String, String> enrollment = enrollmentRecord("STUDENT_ENROLLED", "enrollment-1", "cohort-1");
        ObjectNode value = (ObjectNode) OBJECT_MAPPER.readTree(enrollment.value());
        ((ObjectNode) value.get("payload")).set("courseCohortId", OBJECT_MAPPER.readTree(aliasJson));
        ConsumerRecord<String, String> invalid = record(enrollment.key(), value.toString());

        // WHEN
        courseEventConsumer.onCourseEvent(invalid);

        // THEN
        verifyNoInteractions(courseOrganizationGuard, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(invalid.key()), eq(invalid.value()), anyString());
        verify(ingestionRecorder).recordFailure(argThat(failure -> failure.deadLettered()
                && failure.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @ParameterizedTest
    @ValueSource(strings = {"enrollment_id", "course_cohort_id"})
    @DisplayName("Padded canonical enrollment fields cannot create ownership that differs from projection")
    void onCourseEvent_paddedEnrollmentIdentity_rejectsBeforeOwnership(String field)
            throws JsonProcessingException {
        // GIVEN
        ConsumerRecord<String, String> enrollment = enrollmentRecord("STUDENT_ENROLLED", "enrollment-1", "cohort-1");
        ObjectNode value = (ObjectNode) OBJECT_MAPPER.readTree(enrollment.value());
        ObjectNode payload = (ObjectNode) value.get("payload");
        payload.put(field, " " + payload.get(field).textValue() + " ");
        ConsumerRecord<String, String> invalid = record(enrollment.key(), value.toString());

        // WHEN
        courseEventConsumer.onCourseEvent(invalid);

        // THEN
        verifyNoInteractions(courseOrganizationGuard, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(invalid.key()), eq(invalid.value()), anyString());
        verify(ingestionRecorder).recordFailure(argThat(failure -> failure.deadLettered()
                && failure.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @Test
    @DisplayName("An enrollment whose cohort is owned elsewhere never registers its enrollment identifier")
    void onCourseEvent_foreignEnrollmentCohort_rejectsOrganization() throws JsonProcessingException {
        // GIVEN
        ConsumerRecord<String, String> enrollment = enrollmentRecord("STUDENT_ENROLLED", "enrollment-1", "cohort-1");
        doReturn(false).when(courseOrganizationGuard).registerCourse("cohort-1", TestOrganizations.ORGANIZATION_ID);

        // WHEN
        courseEventConsumer.onCourseEvent(enrollment);

        // THEN
        verify(courseOrganizationGuard).registerCourse("cohort-1", TestOrganizations.ORGANIZATION_ID);
        verify(courseOrganizationGuard, never()).registerCourse(eq("enrollment-1"), any());
        verifyNoInteractions(processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq(enrollment.key()), eq(enrollment.value()), anyString());
        verify(ingestionRecorder).recordFailure(argThat(failure -> failure.deadLettered()
                && failure.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH));
    }

    @Test
    @DisplayName("Duplicate enrollment ingestion keeps cohort ownership and does not count a new processed event")
    void onCourseEvent_duplicateEnrollment_keepsCohortOwnership() throws JsonProcessingException {
        // GIVEN
        ConsumerRecord<String, String> enrollment = enrollmentRecord("STUDENT_UNENROLLED", "enrollment-1", "cohort-1");
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(enrollment);

        // THEN
        verify(courseOrganizationGuard).registerCourse("cohort-1", TestOrganizations.ORGANIZATION_ID);
        verify(courseOrganizationGuard, never()).registerCourse(eq("enrollment-1"), any());
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verifyNoInteractions(deadLetterPublisher);
    }

    /** Builds a canonical enrollment envelope without changing its Kafka key.
     * @param eventType enrollment event type
     * @param enrollmentId Kafka partition key and payload enrollment identity
     * @param cohortId owning cohort identity
     * @return canonical enrollment record
     * @throws JsonProcessingException if a fixture cannot be parsed
     */
    private ConsumerRecord<String, String> enrollmentRecord(String eventType, String enrollmentId, String cohortId)
            throws JsonProcessingException {
        ObjectNode envelope = (ObjectNode) OBJECT_MAPPER.readTree(ROSTER_UPDATED_ENVELOPE);
        envelope.put("event_type", eventType);
        envelope.put("producer", "tema-02-cursos-matricula");
        ObjectNode payload = OBJECT_MAPPER.createObjectNode();
        payload.put("enrollment_id", enrollmentId);
        payload.put("course_cohort_id", cohortId);
        envelope.set("payload", payload);
        return record(enrollmentId, envelope.toString());
    }

    @Test
    @DisplayName("A ROSTER_UPDATED envelope is evaluated by the idempotency registry")
    void onCourseEvent_rosterUpdated_evaluatesIdempotency() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(processedEventRegistry)
                .shouldProcess(TestOrganizations.ORGANIZATION_ID,
                        "29d0e1f2-a3b4-4567-89cd-012345678901", "ROSTER_UPDATED", TOPIC, CONSUMER_NAME);
    }

    @Test
    @DisplayName("A SURVEY_SUBMITTED envelope is accepted without throwing")
    void onCourseEvent_surveySubmitted_doesNotThrow() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        SurveyAnswered answered = new SurveyAnswered("cur-2026-2w2", SurveyDimension.COURSE, 5, false);
        when(surveyParser.parse(any())).thenReturn(Optional.of(answered));
        ConsumerRecord<String, String> eventRecord = record("cur-2026-2w2", SURVEY_SUBMITTED_ENVELOPE);

        // WHEN / THEN
        assertThatCode(() -> courseEventConsumer.onCourseEvent(eventRecord))
                .doesNotThrowAnyException();
        verify(processedEventRegistry).shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A duplicate eventId is discarded without throwing")
    void onCourseEvent_duplicateEventId_doesNotThrow() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(false);
        ConsumerRecord<String, String> duplicateRecord = record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE);

        // WHEN / THEN
        assertThatCode(() -> courseEventConsumer.onCourseEvent(duplicateRecord))
                .doesNotThrowAnyException();
        verify(processedEventRegistry).shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    @DisplayName("A malformed envelope is logged, sent to the DLT and never reaches the registry")
    void onCourseEvent_malformedEnvelope_doesNotReachTheRegistry() {
        // GIVEN
        ConsumerRecord<String, String> malformedRecord = record(null, MALFORMED_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(malformedRecord);

        // THEN
        verifyNoInteractions(processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq((String) null), eq(MALFORMED_ENVELOPE), anyString());
    }

    @Test
    @DisplayName("An envelope missing eventType is logged, sent to the DLT and never reaches the registry")
    void onCourseEvent_missingEventType_doesNotReachTheRegistry() {
        // GIVEN
        ConsumerRecord<String, String> missingTypeRecord = record(null, MISSING_EVENT_TYPE);

        // WHEN
        courseEventConsumer.onCourseEvent(missingTypeRecord);

        // THEN
        verifyNoInteractions(processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq((String) null), eq(MISSING_EVENT_TYPE), anyString());
    }

    @Test
    @DisplayName("An envelope missing eventId is logged, sent to the DLT and never reaches the registry")
    void onCourseEvent_missingEventId_doesNotReachTheRegistry() {
        // GIVEN
        ConsumerRecord<String, String> missingIdRecord = record(null, MISSING_EVENT_ID);

        // WHEN
        courseEventConsumer.onCourseEvent(missingIdRecord);

        // THEN
        verifyNoInteractions(processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq((String) null), eq(MISSING_EVENT_ID), anyString());
    }

    @Test
    @DisplayName("A valid event is never sent to the DLT")
    void onCourseEvent_validEvent_neverSendsToDlt() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(deadLetterPublisher, never()).publish(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("A new courses.events event is recorded as processed for T02")
    void onCourseEvent_newEvent_recordsProcessed() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(true);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A course event that conflicts with its recorded organization goes to the DLT")
    void onCourseEvent_crossOrganization_deadLettersWithoutDeduplication() {
        // GIVEN
        UUID organizationB = UUID.fromString("20000000-0000-4000-8000-000000000002");
        when(organizationResolver.resolve(any(), any())).thenReturn(organizationB);
        doReturn(false).when(courseOrganizationGuard).registerCourse("cur-2026-2w2", organizationB);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(ROSTER_UPDATED_ENVELOPE), anyString());
        verifyNoInteractions(processedEventRegistry);
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH && report.deadLettered()
                && report.organizationId() == null));
    }

    @Test
    @DisplayName("A duplicate eventId is recorded as duplicate and never as processed")
    void onCourseEvent_duplicateEventId_recordsDuplicate() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString())).thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A malformed envelope is recorded as dead-lettered without an envelope")
    void onCourseEvent_malformedEnvelope_recordsDeadLettered() {
        // GIVEN
        ConsumerRecord<String, String> malformedRecord = record(null, MALFORMED_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(malformedRecord);

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MALFORMED_ENVELOPE));
    }

    @Test
    @DisplayName("An envelope missing eventType is recorded as dead-lettered")
    void onCourseEvent_missingEventType_recordsDeadLettered() {
        // GIVEN
        ConsumerRecord<String, String> missingTypeRecord = record(null, MISSING_EVENT_TYPE);

        // WHEN
        courseEventConsumer.onCourseEvent(missingTypeRecord);

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_IDENTIFIERS));
    }

    @Test
    @DisplayName("An envelope missing eventId is recorded as dead-lettered")
    void onCourseEvent_missingEventId_recordsDeadLettered() {
        // GIVEN
        ConsumerRecord<String, String> missingIdRecord = record(null, MISSING_EVENT_ID);

        // WHEN
        courseEventConsumer.onCourseEvent(missingIdRecord);

        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.MISSING_IDENTIFIERS));
    }

    @Test
    @DisplayName("A malformed envelope keeps the Kafka key when it is forwarded to the DLT")
    void onCourseEvent_malformedEnvelopeWithKey_keepsTheKeyOnDlt() {
        // GIVEN
        ConsumerRecord<String, String> malformedRecord = record("cur-2026-2w2", MALFORMED_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(malformedRecord);

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(MALFORMED_ENVELOPE), anyString());
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("SURVEY_SUBMITTED with feature disabled is not parsed, not ingested, not registered and not counted")
    void onCourseEvent_surveySubmitted_whenDisabled_ignoresSurvey() {
        // GIVEN
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUBMITTED_ENVELOPE));

        // THEN
        verifyNoInteractions(surveyParser, surveyIngestion, processedEventRegistry, ingestionRecorder);
    }

    @Test
    @DisplayName("SURVEY_SUBMITTED with feature enabled and valid payload parses and records survey")
    void onCourseEvent_surveySubmitted_whenEnabledAndValid_recordsSurvey() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        SurveyAnswered answered = new SurveyAnswered("cur-2026-2w2", SurveyDimension.COURSE, 5, false);
        when(surveyParser.parse(any())).thenReturn(Optional.of(answered));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUBMITTED_ENVELOPE));

        // THEN
        verify(surveyParser).parse(any());
        verify(surveyIngestion).record(answered.withOrganizationId(TestOrganizations.ORGANIZATION_ID));
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("SURVEY_SUBMITTED whose payload names another course than the record key routes to DLT without registering idempotency")
    void onCourseEvent_surveySubmitted_whenPayloadCourseDiffersFromKey_routesToDlt() {
        // GIVEN a survey that names a course the record key (the one checked against the organization) is not
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        SurveyAnswered foreign = new SurveyAnswered("cur-of-another-organization", SurveyDimension.COURSE, 5, false);
        when(surveyParser.parse(any())).thenReturn(Optional.of(foreign));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUBMITTED_ENVELOPE));

        // THEN nothing is ingested and the event goes to the DLT without calling idempotency registry
        verifyNoInteractions(surveyIngestion, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(SURVEY_SUBMITTED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH && report.organizationId() == null));
    }

    @Test
    @DisplayName("SURVEY_SUBMITTED with feature enabled but invalid payload routes to DLT without registering idempotency")
    void onCourseEvent_surveySubmitted_whenEnabledAndInvalid_routesToDlt() {
        // GIVEN
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        when(surveyParser.parse(any())).thenReturn(Optional.empty());

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUBMITTED_ENVELOPE));

        // THEN
        verify(surveyParser).parse(any());
        verifyNoInteractions(surveyIngestion, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(SURVEY_SUBMITTED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && TOPIC.equals(report.topic()) && report.deadLettered()
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @Test
    @DisplayName("SURVEY_SUBMITTED with valid payload but duplicate eventId records duplicate and skips ingestion")
    void onCourseEvent_surveySubmitted_whenDuplicate_recordsDuplicate() {
        // GIVEN
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        SurveyAnswered answered = new SurveyAnswered("cur-2026-2w2", SurveyDimension.COURSE, 5, false);
        when(surveyParser.parse(any())).thenReturn(Optional.of(answered));
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUBMITTED_ENVELOPE));

        // THEN
        verify(surveyParser).parse(any());
        verifyNoInteractions(surveyIngestion);
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A catalog declaration keyed by the microservice is skipped before the registry and the counters")
    void onCourseEvent_catalogDeclaration_isSkippedBeforeAnyIngestionWork() {
        // GIVEN
        ConsumerRecord<String, String> catalogRecord = record("T02_COURSES", CATALOG_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(catalogRecord);

        // THEN
        verifyNoInteractions(processedEventRegistry, ingestionRecorder, deadLetterPublisher);
    }

    @Test
    @DisplayName("A catalog declaration without organization is skipped before the organization is resolved")
    void onCourseEvent_catalogDeclaration_isSkippedWithoutResolvingOrganization() {
        // GIVEN
        ConsumerRecord<String, String> catalogRecord = record("T02_COURSES", CATALOG_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(catalogRecord);

        // THEN
        verifyNoInteractions(organizationResolver);
    }

    @Test
    @DisplayName("A rejected organization context goes to the DLT with the real cause")
    void onCourseEvent_organizationRejected_deadLettersWithCause() {
        // GIVEN
        when(organizationResolver.resolve(any(), any()))
                .thenThrow(new IllegalArgumentException("Event organization is unknown or suspended"));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(ROSTER_UPDATED_ENVELOPE),
                eq("event organization does not match its trusted context: "
                        + "Event organization is unknown or suspended"));
        verifyNoInteractions(processedEventRegistry);
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED with valid payload parses and records closed survey (contract §7.1)")
    void onCourseEvent_surveySummaryClosed_whenValid_recordsClosed() {
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        SurveySummaryClosed closed = new SurveySummaryClosed(
                "cur-2026-2w2", TestOrganizations.ORGANIZATION_ID, 40, 31,
                new SurveyCsatCounts(1, 2, 5, 12, 8, 3),
                new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7));
        when(surveySummaryClosedParser.parse(any())).thenReturn(Optional.of(closed));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE));

        // THEN
        verify(surveySummaryClosedParser).parse(any());
        verify(surveyIngestion).recordClosed(closed);
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED with privacy violation or unparseable payload routes to DLT without registering idempotency (rule A7)")
    void onCourseEvent_surveySummaryClosed_whenPrivacyViolationOrUnparseable_routesToDlt() {
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        // GIVEN
        when(surveySummaryClosedParser.parse(any())).thenReturn(Optional.empty());

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE));

        // THEN
        verify(surveySummaryClosedParser).parse(any());
        verifyNoInteractions(surveyIngestion, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(SURVEY_SUMMARY_CLOSED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED whose payload names another course than the record key routes to DLT without registering idempotency")
    void onCourseEvent_surveySummaryClosed_whenPayloadCourseDiffersFromKey_routesToDlt() {
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        // GIVEN a closed survey for a course the record key (the one checked against the organization) is not
        SurveySummaryClosed foreign = new SurveySummaryClosed(
                "cur-of-another-organization", TestOrganizations.ORGANIZATION_ID, 40, 31,
                new SurveyCsatCounts(1, 2, 5, 12, 8, 3),
                new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7));
        when(surveySummaryClosedParser.parse(any())).thenReturn(Optional.of(foreign));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE));

        // THEN nothing is ingested and the event goes to the DLT without calling idempotency registry
        verifyNoInteractions(surveyIngestion, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(SURVEY_SUMMARY_CLOSED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH && report.organizationId() == null));
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED with valid payload but duplicate eventId records duplicate and skips ingestion")
    void onCourseEvent_surveySummaryClosed_whenDuplicate_recordsDuplicate() {
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        // GIVEN
        SurveySummaryClosed closed = new SurveySummaryClosed(
                "cur-2026-2w2", TestOrganizations.ORGANIZATION_ID, 40, 31,
                new SurveyCsatCounts(1, 2, 5, 12, 8, 3),
                new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7));
        when(surveySummaryClosedParser.parse(any())).thenReturn(Optional.of(closed));
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE));

        // THEN
        verify(surveySummaryClosedParser).parse(any());
        verifyNoInteractions(surveyIngestion);
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED is ignored while reporting.ingestion.t02-survey-enabled is off")
    void onCourseEvent_surveySummaryClosed_whenFlagOff_isIgnored() {
        // GIVEN
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE));

        // THEN
        verifyNoInteractions(surveySummaryClosedParser, surveyIngestion, deadLetterPublisher, ingestionRecorder);
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED ignored with the flag off is not registered nor counted, so its replay is accepted")
    void onCourseEvent_surveySummaryClosed_flagOffThenOn_theReplayIsIngested() {
        // GIVEN: the same event arrives twice, first with the flag off and then with it on
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(false, true);
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        SurveySummaryClosed closed = new SurveySummaryClosed(
                "cur-2026-2w2", TestOrganizations.ORGANIZATION_ID, 40, 31,
                new SurveyCsatCounts(1, 2, 5, 12, 8, 3), null);
        when(surveySummaryClosedParser.parse(any())).thenReturn(Optional.of(closed));
        ConsumerRecord<String, String> eventRecord = record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(eventRecord);
        courseEventConsumer.onCourseEvent(eventRecord);

        // THEN: only the second delivery reached the registry, the ingestion and the monitor
        verify(processedEventRegistry, times(1))
                .shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString());
        verify(surveyIngestion, times(1)).recordClosed(any());
        verify(ingestionRecorder, times(1)).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("A course event that is not a survey goes through the registry whatever the survey flag says")
    void onCourseEvent_rosterUpdated_withTheSurveyFlagOff_stillGoesThroughTheRegistry() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));

        // THEN
        verify(processedEventRegistry).shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString());
        verifyNoInteractions(surveyIngestionProperties);
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED with duplicate eventId is discarded (rule A12)")
    void onCourseEvent_surveySummaryClosed_duplicateEventId_discards() {
        // GIVEN: the ingestion is on, so the event reaches the registry
        when(surveyIngestionProperties.isT02SurveyEnabled()).thenReturn(true);
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(false);
        SurveySummaryClosed closed = new SurveySummaryClosed(
                "cur-2026-2w2", TestOrganizations.ORGANIZATION_ID, 40, 31,
                new SurveyCsatCounts(1, 2, 5, 12, 8, 3),
                new NpsCounts(0, 0, 1, 0, 1, 4, 4, 6, 8, 7));
        when(surveySummaryClosedParser.parse(any())).thenReturn(Optional.of(closed));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", SURVEY_SUMMARY_CLOSED_ENVELOPE));

        // THEN
        verify(surveySummaryClosedParser).parse(any());
        verifyNoInteractions(surveyIngestion);
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
    }

    @Test
    @DisplayName("SURVEY_SUMMARY_CLOSED without Kafka key routes to DLT (rule A11)")
    void onCourseEvent_surveySummaryClosed_withoutKey_routesToDlt() {
        // GIVEN
        ConsumerRecord<String, String> consumerRecord = record(null, SURVEY_SUMMARY_CLOSED_ENVELOPE);

        // WHEN
        courseEventConsumer.onCourseEvent(consumerRecord);

        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), isNull(), eq(SURVEY_SUMMARY_CLOSED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH));
    }

    private static CohortArchived cohort(String courseId) {
        return new CohortArchived(courseId, null, 21, Map.of("PROMOTED", 20, "DROPPED_OUT", 1));
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED is ignored without registering it while its flag is off")
    void onCourseEvent_cohortArchived_whenFlagOff_isIgnored() {
        // GIVEN the flag is off (a mock answers false)
        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));

        // THEN neither the registry, the counters nor the parser see the event, so a replay is not a duplicate
        verifyNoInteractions(cohortArchivedParser, cohortOutcomeIngestion, processedEventRegistry, ingestionRecorder);
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED with counts stores them for the organization of the envelope")
    void onCourseEvent_cohortArchived_whenValid_storesTheCounts() {
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        when(cohortArchivedParser.parse(any()))
                .thenReturn(CohortArchivedParseResult.withCounts(cohort("cur-2026-2w2")));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));

        // THEN
        verify(cohortOutcomeIngestion).record(cohort("cur-2026-2w2").withOrganizationId(TestOrganizations.ORGANIZATION_ID));
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED from a Courses version without counts is registered and counted but stores nothing")
    void onCourseEvent_cohortArchived_whenWithoutCounts_storesNothing() {
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        when(cohortArchivedParser.parse(any())).thenReturn(CohortArchivedParseResult.withoutCounts());

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));

        // THEN
        verifyNoInteractions(cohortOutcomeIngestion);
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED with a malformed payload routes to DLT without registering idempotency")
    void onCourseEvent_cohortArchived_whenInvalid_routesToDlt() {
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        // GIVEN
        when(cohortArchivedParser.parse(any()))
                .thenReturn(CohortArchivedParseResult.invalid("counts add up to 5 but validated_enrollments is 6"));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));

        // THEN a corrected event can still be processed: its eventId was not reserved
        verifyNoInteractions(cohortOutcomeIngestion, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(COHORT_ARCHIVED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED whose payload names another cohort than the record key routes to DLT")
    void onCourseEvent_cohortArchived_whenPayloadCohortDiffersFromKey_routesToDlt() {
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        // GIVEN counts for a cohort the record key (the one checked against the organization) is not
        when(cohortArchivedParser.parse(any()))
                .thenReturn(CohortArchivedParseResult.withCounts(cohort("cur-of-another-organization")));

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));

        // THEN
        verifyNoInteractions(cohortOutcomeIngestion, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), eq("cur-2026-2w2"), eq(COHORT_ARCHIVED_ENVELOPE), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> "T02".equals(report.sourceTeam())
                && report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH && report.organizationId() == null));
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED with a duplicate eventId records the duplicate and stores nothing")
    void onCourseEvent_cohortArchived_whenDuplicate_recordsDuplicate() {
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        // GIVEN
        when(cohortArchivedParser.parse(any()))
                .thenReturn(CohortArchivedParseResult.withCounts(cohort("cur-2026-2w2")));
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(false);

        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));

        // THEN
        verifyNoInteractions(cohortOutcomeIngestion);
        verify(ingestionRecorder).record(eq("T02"), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    /** Every supported action is projected before lifecycle handling. */
    @ParameterizedTest
    @ValueSource(strings = {"COURSE_COHORT_ACTIVATED", "COURSE_COHORT_ARCHIVED",
            "PROFESSOR_ASSIGNED", "PROFESSOR_UNASSIGNED", "COURSE_COHORT_AI_TOGGLED"})
    @DisplayName("Each supported course action reaches audit projection")
    void onCourseEvent_supportedAction_projectsAudit(String eventType) {
        // GIVEN
        CourseAuditEvent event = enableAudit(eventType, CourseAuditProjectionOutcome.RECORDED);
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord(eventType));
        // THEN
        verify(courseAuditProjector).project(eq(event), anyString(), eq(TestOrganizations.ORGANIZATION_ID), any());
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    /** Directory I/O precedes the transaction for new eligible events. */
    @Test
    @DisplayName("Names resolve outside the transaction and projection runs inside it")
    void onCourseEvent_newAuditDelivery_resolvesBeforeTransaction() {
        // GIVEN
        CourseAuditEvent event = enableAudit("COURSE_COHORT_ARCHIVED",
                CourseAuditProjectionOutcome.RECORDED);
        CourseAuditNames names = CourseAuditNames.builder().courseName("Java").build();
        when(courseAuditNameResolver.resolve(any(), any(), any(), any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return names;
        });
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            return CourseAuditProjectionOutcome.RECORDED;
        }).when(courseAuditProjector).project(eq(event), anyString(), any(), eq(names));
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED"));
        // THEN
        verify(courseAuditNameResolver).resolve(TestOrganizations.ORGANIZATION_ID,
                event.getCohortId(), event.getActorId(), event.getProfessorId());
        verify(courseAuditProjector).project(eq(event), anyString(), any(), eq(names));
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
    }

    /** Already-projected redeliveries skip directory HTTP lookups completely. */
    @Test
    @DisplayName("Already projected events skip external name resolution")
    void onCourseEvent_duplicateAuditDelivery_skipsNameResolution() {
        // GIVEN
        CourseAuditEvent event = enableAudit("COURSE_COHORT_ARCHIVED",
                CourseAuditProjectionOutcome.DUPLICATE);
        when(courseAuditProjector.alreadyProjected(eq(TestOrganizations.ORGANIZATION_ID), anyString()))
                .thenReturn(true);
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED"));
        // THEN
        verifyNoInteractions(courseAuditNameResolver);
        verify(courseAuditProjector).project(eq(event), anyString(), eq(TestOrganizations.ORGANIZATION_ID), isNull());
    }

    /** Foreign courses reject before external name resolution. */
    @Test
    @DisplayName("Foreign course ownership skips external name resolution")
    void onCourseEvent_foreignCourse_skipsNameResolution() {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.parsed(
                CourseAuditEvent.builder().eventType("COURSE_COHORT_ACTIVATED")
                        .cohortId(TestOrganizations.ORGANIZATION_ID).build()));
        when(courseOrganizationGuard.isForeignCourse(TestOrganizations.ORGANIZATION_ID.toString(),
                TestOrganizations.ORGANIZATION_ID)).thenReturn(true);
        doReturn(false).when(courseOrganizationGuard).registerCourse(anyString(), any(UUID.class));
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ACTIVATED"));
        // THEN
        verifyNoInteractions(courseAuditNameResolver, courseAuditProjector);
        verify(deadLetterPublisher).publish(eq(TOPIC), anyString(), anyString(), anyString());
    }

    /** Unsupported parsing leaves the existing lifecycle path untouched. */
    @Test
    @DisplayName("Unsupported audit types keep their existing lifecycle handling")
    void onCourseEvent_unsupportedAudit_skipsProjection() {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.unsupported());
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", ROSTER_UPDATED_ENVELOPE));
        // THEN
        verifyNoInteractions(courseAuditProjector);
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    /** Malformed payloads never reserve either consumer identity. */
    @Test
    @DisplayName("Malformed audit payloads are dead-lettered before deduplication")
    void onCourseEvent_invalidAudit_deadLettersWithoutReservation() {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.invalid("actor_id must be a UUID"));
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ACTIVATED"));
        // THEN
        verifyNoInteractions(courseAuditProjector, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), anyString(), anyString(), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason() == IngestionFailureReason.INVALID_PAYLOAD));
    }

    /** Audit-only validation cannot suppress valid lifecycle counts.
     * @param reason audit-specific rejection diagnostic
     */
    @ParameterizedTest
    @ValueSource(strings = {"actor_id must be a UUID", "archived_at must be an ISO-8601 instant"})
    @DisplayName("Invalid archive audit facts report a failure but still store counts")
    void onCourseEvent_invalidArchivedAudit_continuesCountsWithoutDlt(String reason) {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.invalid(reason));
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        when(cohortArchivedParser.parse(any())).thenReturn(CohortArchivedParseResult.withCounts(cohort("cur-2026-2w2")));
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", COHORT_ARCHIVED_ENVELOPE));
        // THEN
        verify(cohortOutcomeIngestion).record(any(CohortArchived.class));
        verifyNoInteractions(deadLetterPublisher, courseAuditProjector, courseAuditNameResolver);
        verify(ingestionRecorder).recordFailure(argThat(report -> !report.deadLettered()
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD
                && report.detail().contains("audit projection")));
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    /** Archive key checks remain mandatory despite an invalid audit field.
     * @param field current or legacy cohort identity field
     * @param countsEnabled lifecycle flag position
     * @throws JsonProcessingException if fixture decoding fails
     */
    @ParameterizedTest
    @CsvSource({"course_cohort_id,true", "course_cohort_id,false", "courseCohortId,true", "courseCohortId,false"})
    @DisplayName("Invalid archive audit fields cannot bypass the record key check")
    void onCourseEvent_invalidArchiveWithKeyMismatch_deadLetters(String field, boolean countsEnabled)
            throws JsonProcessingException {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.invalid("actor_id must be a UUID"));
        lenient().when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(countsEnabled);
        ObjectNode root = (ObjectNode) OBJECT_MAPPER.readTree(COHORT_ARCHIVED_ENVELOPE);
        ObjectNode payload = (ObjectNode) root.path("payload");
        payload.remove("course_cohort_id");
        payload.put(field, "another-cohort");
        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", root.toString()));
        // THEN
        verify(deadLetterPublisher).publish(eq(TOPIC), anyString(), anyString(), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.deadLettered()
                && report.reason() == IngestionFailureReason.ORGANIZATION_MISMATCH));
        verifyNoInteractions(courseAuditProjector, courseAuditNameResolver, cohortArchivedParser,
                cohortOutcomeIngestion, processedEventRegistry);
    }

    /** An absent audit cohort does not require dereferencing a missing tree.
     * @param payloadJson malformed audit payload
     * @throws JsonProcessingException if fixture decoding fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"missing", "null", "{}", "[]", "{\"course_cohort_id\":null}", "{\"course_cohort_id\":42}"})
    @DisplayName("Invalid archive structure with counts disabled reports only an audit failure")
    void onCourseEvent_invalidArchiveStructure_reportsAuditFailure(String payloadJson) throws JsonProcessingException {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.invalid("payload is invalid"));
        ObjectNode root = (ObjectNode) OBJECT_MAPPER.readTree(COHORT_ARCHIVED_ENVELOPE);
        if ("missing".equals(payloadJson)) {
            root.remove("payload");
        } else {
            root.set("payload", OBJECT_MAPPER.readTree(payloadJson));
        }
        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", root.toString()));
        // THEN
        verify(ingestionRecorder).recordFailure(argThat(report -> !report.deadLettered()
                && report.reason() == IngestionFailureReason.INVALID_PAYLOAD));
        verifyNoInteractions(deadLetterPublisher, cohortArchivedParser, cohortOutcomeIngestion, processedEventRegistry);
    }

    /** The listener proxy must not open a transaction around preparation.
     * @throws NoSuchMethodException if the listener signature changes
     */
    @Test
    @DisplayName("The listener entry point has no declarative transaction")
    void onCourseEvent_entryPoint_hasNoTransactionalAnnotation() throws NoSuchMethodException {
        // GIVEN
        // WHEN
        Transactional annotation = CourseEventConsumer.class.getMethod("onCourseEvent", ConsumerRecord.class)
                .getAnnotation(Transactional.class);
        // THEN
        assertThat(annotation).isNull();
        assertThat(CourseEventConsumer.class.getAnnotation(Transactional.class)).isNull();
    }

    /** The key is the ownership-checked identity, not an arbitrary payload. */
    @Test
    @DisplayName("A payload cohort different from the key never reaches projection")
    void onCourseEvent_auditKeyMismatch_deadLetters() {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.parsed(
                CourseAuditEvent.builder().cohortId(UUID.randomUUID()).build()));
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ACTIVATED"));
        // THEN
        verifyNoInteractions(courseAuditProjector, processedEventRegistry);
        verify(deadLetterPublisher).publish(eq(TOPIC), anyString(), anyString(), anyString());
        verify(ingestionRecorder).recordFailure(argThat(report -> report.reason()
                == IngestionFailureReason.ORGANIZATION_MISMATCH));
    }

    /** The counts kill switch cannot suppress audit ingestion or its counter. */
    @ParameterizedTest
    @ValueSource(strings = {"RECORDED", "DUPLICATE"})
    @DisplayName("Archived counts disabled still records exactly one audit outcome")
    void onCourseEvent_countsDisabled_countsAuditOnce(String outcomeName) {
        // GIVEN
        CourseAuditProjectionOutcome outcome = CourseAuditProjectionOutcome.valueOf(outcomeName);
        enableAudit("COURSE_COHORT_ARCHIVED", outcome);
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED"));
        // THEN
        verifyNoInteractions(processedEventRegistry, cohortArchivedParser, cohortOutcomeIngestion);
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(
                outcome == CourseAuditProjectionOutcome.DUPLICATE ? IngestionOutcome.DUPLICATE : IngestionOutcome.PROCESSED));
    }

    /** The main path owns the duplicate counter when counts are enabled. */
    @Test
    @DisplayName("Audit and lifecycle duplicates increment the monitor only once")
    void onCourseEvent_bothConsumersDuplicate_countsOnce() {
        // GIVEN
        enableAudit("COURSE_COHORT_ARCHIVED", CourseAuditProjectionOutcome.DUPLICATE);
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        when(cohortArchivedParser.parse(any())).thenReturn(CohortArchivedParseResult.withoutCounts());
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED"));
        // THEN
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.DUPLICATE));
        verify(ingestionRecorder, never()).record(anyString(), anyString(), any(), eq(IngestionOutcome.PROCESSED));
    }

    /** Projection errors escape so Kafka retries the listener transaction. */
    @Test
    @DisplayName("Projection failures propagate without local dead-lettering")
    void onCourseEvent_projectionFails_propagates() {
        // GIVEN
        CourseAuditEvent event = CourseAuditEvent.builder()
                .cohortId(TestOrganizations.ORGANIZATION_ID).build();
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.parsed(event));
        doThrow(new IllegalStateException("Projection unavailable")).when(courseAuditProjector)
                .project(eq(event), anyString(), any(), any());
        // WHEN
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED")));
        // THEN
        assertThat(failure).hasMessage("Projection unavailable");
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
        verifyNoInteractions(deadLetterPublisher, ingestionRecorder, processedEventRegistry);
    }

    /** Valid archived counts commit independently even when isolated audit projection fails. */
    @Test
    @DisplayName("Isolated audit failure preserves archive counts without DLT or rollback")
    void onCourseEvent_archivedCountsEnabled_isolatesProjectionFailure() {
        // GIVEN
        CourseAuditEvent event = CourseAuditEvent.builder()
                .eventType("COURSE_COHORT_ARCHIVED")
                .cohortId(TestOrganizations.ORGANIZATION_ID).build();
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.parsed(event));
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        when(cohortArchivedParser.parse(any())).thenReturn(CohortArchivedParseResult.withCounts(
                cohort(TestOrganizations.ORGANIZATION_ID.toString())));
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        doThrow(new IllegalStateException("Audit storage unavailable")).when(courseAuditProjector)
                .project(eq(event), anyString(), eq(TestOrganizations.ORGANIZATION_ID), any());
        // WHEN
        assertThatCode(() -> courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED")))
                .doesNotThrowAnyException();
        // THEN
        verify(cohortOutcomeIngestion).record(any(CohortArchived.class));
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
        verify(ingestionRecorder).recordFailure(argThat(report -> !report.deadLettered()
                && report.reason() == IngestionFailureReason.PROCESSING_ERROR
                && "isolated course audit projection failed".equals(report.detail())));
        verifyNoInteractions(deadLetterPublisher);
        assertThat(meterRegistry.counter("backoffice_audit_write_failures_total",
                "event_type", "COURSE_COHORT_ARCHIVED").count()).isEqualTo(1.0);
    }

    /** Invalid archive counts dead-letter in TX A and skip TX B audit projection. */
    @Test
    @DisplayName("Invalid archive counts reject in TX A without triggering TX B projection")
    void onCourseEvent_archivedCountsInvalid_skipsIsolatedAuditProjection() {
        // GIVEN
        CourseAuditEvent event = CourseAuditEvent.builder()
                .eventType("COURSE_COHORT_ARCHIVED")
                .cohortId(TestOrganizations.ORGANIZATION_ID).build();
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.parsed(event));
        when(surveyIngestionProperties.isT02CohortArchivedEnabled()).thenReturn(true);
        when(cohortArchivedParser.parse(any())).thenReturn(CohortArchivedParseResult.invalid("bad counts"));
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED"));
        // THEN
        verifyNoInteractions(courseAuditProjector, cohortOutcomeIngestion);
        verify(deadLetterPublisher).publish(eq(TOPIC), anyString(), anyString(), anyString());
    }

    /** Disabling audit avoids parsing and projection but preserves ingestion. */
    @Test
    @DisplayName("The audit kill switch leaves the lifecycle consumer active")
    void onCourseEvent_auditDisabled_keepsLifecycle() {
        // GIVEN
        when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(true);
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ACTIVATED"));
        // THEN
        verifyNoInteractions(courseAuditParser, courseAuditProjector);
        verify(ingestionRecorder).record(eq(SOURCE_TEAM), eq(TOPIC), any(), eq(IngestionOutcome.PROCESSED));
    }

    /** A concurrent switch change must not invent a monitor outcome. */
    @Test
    @DisplayName("A disabled projector does not count an audit-only delivery")
    void onCourseEvent_projectorDisabled_doesNotCount() {
        // GIVEN
        enableAudit("COURSE_COHORT_ARCHIVED", CourseAuditProjectionOutcome.DISABLED);
        // WHEN
        courseEventConsumer.onCourseEvent(auditRecord("COURSE_COHORT_ARCHIVED"));
        // THEN
        verifyNoInteractions(ingestionRecorder, processedEventRegistry, cohortOutcomeIngestion);
    }

    /** Resolved organization is normalized without dropping extra metadata. */
    @Test
    @DisplayName("Audit parsing receives trusted organization and correlation")
    void onCourseEvent_headerOrganization_preservesCorrelation() {
        // GIVEN
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.unsupported());
        String value = ROSTER_UPDATED_ENVELOPE.replaceFirst("\\{", "{\"correlation_id\":\"request-1\",");
        // WHEN
        courseEventConsumer.onCourseEvent(record("cur-2026-2w2", value));
        // THEN
        verify(courseAuditParser).parse(argThat((JsonNode json) -> json.path("organization_id").asText()
                .equals(TestOrganizations.ORGANIZATION_ID.toString())
                && json.path("correlation_id").asText().equals("request-1")));
        verifyNoInteractions(courseAuditProjector);
    }

    /** Stubs a supported event matching the test key.
     * @param eventType action under test
     * @param outcome projection outcome
     * @return parsed facts passed to the projector
     */
    private CourseAuditEvent enableAudit(String eventType, CourseAuditProjectionOutcome outcome) {
        CourseAuditEvent event = CourseAuditEvent.builder().eventType(eventType)
                .cohortId(TestOrganizations.ORGANIZATION_ID).build();
        when(courseAuditProperties.isEnabled()).thenReturn(true);
        when(courseAuditParser.parse(any(JsonNode.class))).thenReturn(CourseAuditParseResult.parsed(event));
        lenient().when(courseAuditProjector.project(eq(event), anyString(), any(), any())).thenReturn(outcome);
        if (!"COURSE_COHORT_ARCHIVED".equals(eventType)) {
            when(processedEventRegistry.shouldProcess(any(UUID.class), anyString(), anyString(), anyString(), anyString()))
                    .thenReturn(true);
        }
        return event;
    }

    /** Supplies an envelope while the parser remains mocked.
     * @param eventType action under test
     * @return ownership-compatible test record
     */
    private ConsumerRecord<String, String> auditRecord(String eventType) {
        return record(TestOrganizations.ORGANIZATION_ID.toString(),
                ROSTER_UPDATED_ENVELOPE.replace("ROSTER_UPDATED", eventType));
    }
}
