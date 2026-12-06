package ar.edu.utn.frc.tup.p4.community.integration.kafka.consumer;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortCommunityService;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortMembershipPort;
import ar.edu.utn.frc.tup.p4.community.cohorts.services.CohortPermissionService;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.dedup.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class CourseCohortEventsConsumerTest {

    private static final String TOPIC = "courses.events";
    private static final String PRODUCER = "tema-02-cursos-matricula";
    private static final String ACTIVATED = "COURSE_COHORT_ACTIVATED";
    private static final String ARCHIVED = "COURSE_COHORT_ARCHIVED";
    private static final String STUDENT_UNENROLLED = "STUDENT_UNENROLLED";
    private static final String PROFESSOR_UNASSIGNED = "PROFESSOR_UNASSIGNED";
    private static final UUID COHORT_ID = UUID.fromString("7d2c5e1a-9b2c-4c8d-a1e2-3f4b5c6d7e8f");
    private static final UUID STUDENT_ID = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final UUID PROFESSOR_ID = UUID.fromString("66666666-7777-8888-9999-000000000000");
    private static final UUID ORGANIZATION_ID = TestOrganizations.ORGANIZATION_ID;

    private ObjectMapper objectMapper;
    private ProcessedEventRepository processedEventRepository;
    private CohortCommunityService cohortCommunityService;
    private CohortMembershipPort cohortMembershipPort;
    private CohortPermissionService cohortPermissionService;
    private Acknowledgment acknowledgment;
    private CourseCohortEventsConsumer consumer;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        processedEventRepository = mock(ProcessedEventRepository.class);
        cohortCommunityService = mock(CohortCommunityService.class);
        cohortMembershipPort = mock(CohortMembershipPort.class);
        cohortPermissionService = mock(CohortPermissionService.class);
        acknowledgment = mock(Acknowledgment.class);
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID)))
                .thenReturn(true);
        consumer = new CourseCohortEventsConsumer(
                objectMapper,
                processedEventRepository,
                cohortCommunityService,
                cohortMembershipPort,
                cohortPermissionService,
                PRODUCER);
    }

    private Map<String, Object> payload() {
        return Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "course_base_id", UUID.randomUUID().toString(),
                "institution_id", UUID.randomUUID().toString(),
                "start_date", "2026-08-01",
                "end_date", "2026-12-15");
    }

    private String envelopeJson(final String eventType,
                                final Map<String, Object> body,
                                final String producer) throws Exception {
        final Envelope envelope = new Envelope(
                UUID.randomUUID().toString(),
                eventType,
                1,
                OffsetDateTime.now(ZoneOffset.UTC).toString(),
                producer,
                objectMapper.valueToTree(body), TestOrganizations.ORGANIZATION_ID);
        return objectMapper.writeValueAsString(envelope);
    }

    private String envelopeJson(final String eventType, final Map<String, Object> body)
            throws Exception {
        return envelopeJson(eventType, body, PRODUCER);
    }

    @Test
    @DisplayName("COURSE_COHORT_ACTIVATED provisiona la comunidad de la cohorte y confirma el offset")
    void activatedEventProvisionsCommunity() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        consumer.handle(envelopeJson(ACTIVATED, payload()), TOPIC, acknowledgment);

        verify(cohortCommunityService).ensureProvisioned(COHORT_ID, ORGANIZATION_ID);
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED archiva la comunidad de la cohorte y confirma el offset")
    void archivedEventArchivesCommunity() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        final String archivedAtStr = "2026-12-20T03:00:00Z";
        final Map<String, Object> body = Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "course_base_id", UUID.randomUUID().toString(),
                "archived_at", archivedAtStr,
                "actor_id", UUID.randomUUID().toString());

        consumer.handle(envelopeJson(ARCHIVED, body), TOPIC, acknowledgment);

        verify(cohortCommunityService).archive(COHORT_ID, java.time.Instant.parse(archivedAtStr), ORGANIZATION_ID);
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("COURSE_COHORT_ARCHIVED duplicado no vuelve a archivar ni a marcarse")
    void duplicatedArchivedEventIsNotReprocessed() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(true);

        final Map<String, Object> body = Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "course_base_id", UUID.randomUUID().toString(),
                "archived_at", "2026-12-20T03:00:00Z");

        consumer.handle(envelopeJson(ARCHIVED, body), TOPIC, acknowledgment);

        verify(cohortCommunityService, never()).archive(any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Cuando el archivo de comunidad falla, el reintento lo archiva y no marca procesado prematuramente")
    void archivalFails_redeliveryArchivesIt() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        doThrow(new RuntimeException("Simulated transient error during archival"))
                .when(cohortCommunityService).archive(any(), any(), any());

        final Map<String, Object> body = Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "course_base_id", UUID.randomUUID().toString(),
                "archived_at", "2026-12-20T03:00:00Z");
        final String record = envelopeJson(ARCHIVED, body);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated transient error");

        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();

        // Redelivery / retry
        reset(cohortCommunityService);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(cohortCommunityService).archive(COHORT_ID, java.time.Instant.parse("2026-12-20T03:00:00Z"),
                ORGANIZATION_ID);
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un ARCHIVED sin course_cohort_id va a la DLT y no confirma el offset")
    void archivedWithoutCohortIdFails() throws Exception {
        final String json = envelopeJson(ARCHIVED, Map.of("archived_at", "2026-12-20T03:00:00Z"));

        assertThatThrownBy(() -> consumer.handle(json, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("course_cohort_id");

        verify(cohortCommunityService, never()).archive(any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("STUDENT_UNENROLLED invalida la cache de membresia, revoca moderador y confirma offset")
    void studentUnenrolledEventInvalidatesCacheAndRevokesModerator() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        final String unenrolledAtStr = "2026-10-18T15:30:00Z";
        final Map<String, Object> body = Map.of(
                "enrollment_id", UUID.randomUUID().toString(),
                "course_cohort_id", COHORT_ID.toString(),
                "student_id", STUDENT_ID.toString(),
                "reason", "DROPPED",
                "performed_by_user_id", UUID.randomUUID().toString(),
                "unenrolled_at", unenrolledAtStr);

        consumer.handle(envelopeJson(STUDENT_UNENROLLED, body), TOPIC, acknowledgment);

        verify(cohortMembershipPort).invalidateMembership(COHORT_ID, STUDENT_ID, ORGANIZATION_ID);
        verify(cohortPermissionService).revokeActiveModerators(
                COHORT_ID, STUDENT_ID, ORGANIZATION_ID, Instant.parse(unenrolledAtStr), "STUDENT_UNENROLLED");
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("PROFESSOR_UNASSIGNED invalida la cache de membresia y confirma offset sin tocar moderadores")
    void professorUnassignedEventInvalidatesCache() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        final Map<String, Object> body = Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "course_base_id", UUID.randomUUID().toString(),
                "professor_id", PROFESSOR_ID.toString(),
                "unassigned_by_user_id", UUID.randomUUID().toString(),
                "unassigned_at", "2026-10-18T16:00:00Z");

        consumer.handle(envelopeJson(PROFESSOR_UNASSIGNED, body), TOPIC, acknowledgment);

        verify(cohortMembershipPort).invalidateMembership(COHORT_ID, PROFESSOR_ID, ORGANIZATION_ID);
        verify(cohortPermissionService, never()).revokeActiveModerators(any(), any(), any(), any(), any());
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("STUDENT_UNENROLLED sin student_id va a la DLT y no confirma el offset")
    void studentUnenrolledWithoutStudentIdFails() throws Exception {
        final Map<String, Object> body = Map.of("course_cohort_id", COHORT_ID.toString());

        assertThatThrownBy(() -> consumer.handle(envelopeJson(STUDENT_UNENROLLED, body), TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("student_id");

        verify(cohortMembershipPort, never()).invalidateMembership(any(), any(), any());
        verify(cohortPermissionService, never()).revokeActiveModerators(any(), any(), any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("PROFESSOR_UNASSIGNED sin professor_id va a la DLT y no confirma el offset")
    void professorUnassignedWithoutProfessorIdFails() throws Exception {
        final Map<String, Object> body = Map.of("course_cohort_id", COHORT_ID.toString());

        assertThatThrownBy(() -> consumer.handle(envelopeJson(PROFESSOR_UNASSIGNED, body), TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("professor_id");

        verify(cohortMembershipPort, never()).invalidateMembership(any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("STUDENT_UNENROLLED duplicado no vuelve a invalidar ni a revocar")
    void duplicatedStudentUnenrolledIsNotReprocessed() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(true);

        final Map<String, Object> body = Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "student_id", STUDENT_ID.toString());

        consumer.handle(envelopeJson(STUDENT_UNENROLLED, body), TOPIC, acknowledgment);

        verify(cohortMembershipPort, never()).invalidateMembership(any(), any(), any());
        verify(cohortPermissionService, never()).revokeActiveModerators(any(), any(), any(), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Cuando la revocacion de moderador falla, el reintento procesa y no marca procesado prematuramente")
    void studentUnenrolledFails_redeliveryProcessesIt() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        doThrow(new RuntimeException("Simulated db error"))
                .when(cohortPermissionService).revokeActiveModerators(any(), any(), any(), any(), any());

        final Map<String, Object> body = Map.of(
                "course_cohort_id", COHORT_ID.toString(),
                "student_id", STUDENT_ID.toString());
        final String record = envelopeJson(STUDENT_UNENROLLED, body);

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated db error");

        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();

        // Redelivery / retry
        reset(cohortPermissionService);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(cohortMembershipPort, org.mockito.Mockito.times(2))
                .invalidateMembership(COHORT_ID, STUDENT_ID, ORGANIZATION_ID);
        verify(cohortPermissionService).revokeActiveModerators(
                eq(COHORT_ID), eq(STUDENT_ID), eq(ORGANIZATION_ID), any(), eq("STUDENT_UNENROLLED"));
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un tipo de evento no tratado se confirma sin tocar la comunidad ni el deduplicador")
    void otherEventTypesAreAcknowledgedWithoutSideEffects() throws Exception {
        consumer.handle(envelopeJson("PROFESSOR_ASSIGNED", payload()), TOPIC, acknowledgment);

        verify(cohortCommunityService, never()).ensureProvisioned(any(), any());
        verify(cohortCommunityService, never()).archive(any(), any(), any());
        verify(cohortMembershipPort, never()).invalidateMembership(any(), any(), any());
        verify(cohortPermissionService, never()).revokeActiveModerators(any(), any(), any(), any(), any());
        verify(processedEventRepository, never()).exists(any(UUID.class), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un event_id ya procesado no vuelve a provisionar la comunidad ni a marcarse")
    void duplicatedEventIdIsNotReprocessed() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID))).thenReturn(true);

        consumer.handle(envelopeJson(ACTIVATED, payload()), TOPIC, acknowledgment);

        verify(cohortCommunityService, never()).ensureProvisioned(any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Cuando el aprovisionamiento falla, el reintento lo aprovisiona y no marca procesado prematuramente")
    void provisioningFails_redeliveryProvisionsIt() throws Exception {
        when(processedEventRepository.exists(any(UUID.class), any(), any(UUID.class))).thenReturn(false);
        when(processedEventRepository.markProcessed(any(UUID.class), any(), any(UUID.class))).thenReturn(true);

        doThrow(new RuntimeException("Simulated transient 503 from course service"))
                .when(cohortCommunityService).ensureProvisioned(COHORT_ID, ORGANIZATION_ID);

        final String record = envelopeJson(ACTIVATED, payload());

        assertThatThrownBy(() -> consumer.handle(record, TOPIC, acknowledgment))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("Simulated transient 503");

        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();

        // Redelivery / retry
        reset(cohortCommunityService);
        consumer.handle(record, TOPIC, acknowledgment);

        verify(cohortCommunityService).ensureProvisioned(COHORT_ID, ORGANIZATION_ID);
        verify(processedEventRepository).markProcessed(any(UUID.class), eq(TOPIC), eq(ORGANIZATION_ID));
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un evento de otro producer se descarta sin siquiera deduplicarlo")
    void eventFromAnotherProducerIsDiscarded() throws Exception {
        consumer.handle(envelopeJson(ACTIVATED, payload(), "tema-OTRO-service"), TOPIC, acknowledgment);

        verify(cohortCommunityService, never()).ensureProvisioned(any());
        verify(processedEventRepository, never()).exists(any(UUID.class), any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Un ACTIVATED sin course_cohort_id va a la DLT y no confirma el offset")
    void activatedWithoutCohortIdFails() throws Exception {
        final String json = envelopeJson(ACTIVATED, Map.of("start_date", "2026-08-01"));

        assertThatThrownBy(() -> consumer.handle(json, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("course_cohort_id");

        verify(cohortCommunityService, never()).ensureProvisioned(any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Un course_cohort_id que no es UUID va a la DLT y no confirma el offset")
    void activatedWithMalformedCohortIdFails() throws Exception {
        final String json = envelopeJson(ACTIVATED, Map.of("course_cohort_id", "no-es-uuid"));

        assertThatThrownBy(() -> consumer.handle(json, TOPIC, acknowledgment))
                .isInstanceOf(IllegalArgumentException.class);

        verify(cohortCommunityService, never()).ensureProvisioned(any(), any());
        verify(processedEventRepository, never()).markProcessed(any(UUID.class), any(), any());
        verify(acknowledgment, never()).acknowledge();
    }

    @Test
    @DisplayName("Un tipo no manejado sin organization_id se confirma sin fallar")
    void unhandledEventWithoutOrganizationIsSkipped() throws Exception {
        final String record = objectMapper.writeValueAsString(new Envelope(UUID.randomUUID().toString(),
                "SOME_GLOBAL_EVENT", 1, OffsetDateTime.now(ZoneOffset.UTC).toString(), PRODUCER,
                objectMapper.valueToTree(Map.of()), null));

        consumer.handle(record, TOPIC, acknowledgment);

        verifyNoInteractions(cohortCommunityService);
        verify(acknowledgment).acknowledge();
    }
}
