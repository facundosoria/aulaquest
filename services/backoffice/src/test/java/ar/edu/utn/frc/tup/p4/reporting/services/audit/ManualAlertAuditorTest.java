package ar.edu.utn.frc.tup.p4.reporting.services.audit;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecorder;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlert;
import ar.edu.utn.frc.tup.p4.reporting.entities.ManualAlertRecipients;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies plain snapshots and trusted identity for alert administration. */
@Tag("unit")
@DisplayName("Manual alert audit records")
@ExtendWith(MockitoExtension.class)
class ManualAlertAuditorTest {

    /** Stable resource identifier with a readable audit prefix. */
    private static final UUID ALERT_ID = UUID.fromString("abcdef12-0000-0000-0000-000000000001");
    /** Canonical course identifier. */
    private static final UUID COURSE_ID = UUID.fromString("12345678-0000-0000-0000-000000000002");
    /** Recorder participating in the caller transaction. */
    @Mock
    private AuditRecorder recorder;
    /** Shared identity policy, isolated from thread-local authentication. */
    @Mock
    private AuditActorResolver actorResolver;
    /** Trusted correlation resolver. */
    @Mock
    private AuditCorrelationResolver correlationResolver;
    /** Component under test. */
    @InjectMocks
    private ManualAlertAuditor auditor;
    /** Request carrying trusted organization context. */
    private MockHttpServletRequest request;

    /** Installs an organization request and a resolved administrator. */
    @BeforeEach
    void setUp() {
        mockActor("admin-id", "ADMIN", AuditActorKind.PERSON);
        request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

    }

    /** Prevents thread-local context leaking into other tests. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Verifies creation metadata excludes private message contents. */
    @Test
    @DisplayName("Creation stores only safe metadata, never the message")
    void created_newAlert_recordsSafeSnapshot() {
        // GIVEN
        ManualAlert alert = alert(COURSE_ID.toString());
        when(correlationResolver.current()).thenReturn("request-1");
        // WHEN
        auditor.created(alert);
        // THEN
        AuditRecord record = recorded();
        assertEquals("MANUAL_ALERT_CREATED", record.getEventType());
        assertEquals("MANUAL_ALERT", record.getEntityType());
        assertEquals("MANUAL-ABCDEF12", record.getEntityKey());
        assertEquals("Exam reminder", record.getEntityLabel());
        assertEquals(TestOrganizations.ORGANIZATION_ID, record.getOrganizationId());
        assertEquals(COURSE_ID, record.getCourseId());
        assertEquals("admin-id", record.getActorId());
        assertEquals("ADMIN", record.getActorRole());
        assertEquals(AuditActorKind.PERSON, record.getActorKind());
        assertNull(record.getActorName());
        assertNull(record.getOldValue());
        assertNull(record.getReason());
        assertEquals("request-1", record.getCorrelationId());
        assertEquals(Map.of("id", ALERT_ID.toString(), "title", "Exam reminder",
                "recipients", "ALL_COURSE", "notices_count", 1,
                "course_id", COURSE_ID.toString()), record.getNewValue());
    }

    /** Verifies the original metadata is captured without the private text. */
    @Test
    @DisplayName("Deletion stores only original title, identifier and course")
    void deleted_existingAlert_recordsSafeSnapshot() {
        // GIVEN
        ManualAlert alert = alert(COURSE_ID.toString());
        // WHEN
        auditor.deleted(alert);
        // THEN
        AuditRecord record = recorded();
        assertEquals("MANUAL_ALERT_DELETED", record.getEventType());
        assertEquals("MANUAL_ALERT", record.getEntityType());
        assertEquals("MANUAL-ABCDEF12", record.getEntityKey());
        assertEquals("Exam reminder", record.getEntityLabel());
        assertEquals(Map.of("id", ALERT_ID.toString(), "title", "Exam reminder",
                "course_id", COURSE_ID.toString()), record.getOldValue());
        assertEquals(Map.of("deleted", true), record.getNewValue());
    }

    /** Preserves missing and non-UUID course text on creation. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"CS-101", " "})
    @DisplayName("Creation preserves raw course identifiers without inventing UUIDs")
    void created_nonUuidCourse_keepsRawCourse(String courseId) {
        // GIVEN
        ManualAlert alert = alert(courseId);
        // WHEN
        auditor.created(alert);
        // THEN
        AuditRecord record = recorded();
        assertNull(record.getCourseId());
        assertEquals(courseId, ((Map<?, ?>) record.getNewValue()).get("course_id"));
    }

    /** Preserves legacy course identifiers without inventing UUIDs. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"CS-101", " "})
    @DisplayName("Deletion preserves optional course text in its snapshot")
    void deleted_nonUuidCourse_keepsRawCourse(String courseId) {
        // GIVEN
        ManualAlert alert = alert(courseId);
        // WHEN
        auditor.deleted(alert);
        // THEN
        AuditRecord record = recorded();
        assertNull(record.getCourseId());
        assertEquals(courseId, ((Map<?, ?>) record.getOldValue()).get("course_id"));
    }

    /** Does not invent a person when trusted authentication is unavailable. */
    @Test
    @DisplayName("Missing authentication does not fabricate a person")
    void deleted_missingAuthentication_recordsSystemOrigin() {
        // GIVEN
        mockActor(null, null, AuditActorKind.SYSTEM);
        // WHEN
        auditor.deleted(alert(null));
        // THEN
        AuditRecord record = recorded();
        assertNull(record.getActorId());
        assertNull(record.getActorRole());
        assertEquals(AuditActorKind.SYSTEM, record.getActorKind());
    }

    /** Service principals need not carry a role authority. */
    @Test
    @DisplayName("A scope-only service records the shared service role")
    void deleted_scopeOnlyService_recordsServiceOrigin() {
        // GIVEN
        mockActor("service-id", "MS", AuditActorKind.SERVICE);
        // WHEN
        auditor.deleted(alert(null));
        // THEN
        AuditRecord record = recorded();
        assertEquals(AuditActorKind.SERVICE, record.getActorKind());
        assertEquals("MS", record.getActorRole());
    }

    /** Failures must reach the local transaction rather than being swallowed. */
    @Test
    @DisplayName("Recorder failure propagates for transactional rollback")
    void deleted_recorderFailure_propagatesException() {
        // GIVEN
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(recorder).record(any(AuditRecord.class));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> auditor.deleted(alert(null)));
        // THEN
        assertEquals(failure, thrown);
    }

    /** Missing organization fails closed before writing. */
    @Test
    @DisplayName("Missing organization prevents audit persistence")
    void deleted_missingOrganization_rejectsWrite() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        // WHEN
        assertThrows(ResponseStatusException.class,
                () -> auditor.deleted(alert(null)));
        // THEN
        verifyNoInteractions(recorder);
    }

    /** Supplies the shared identity without reading authentication context.
     * @param actorId principal identifier
     * @param role trusted role
     * @param kind origin of the action
     */
    private void mockActor(String actorId, String role, AuditActorKind kind) {
        when(actorResolver.current()).thenReturn(AuditActor.builder()
                .actorId(actorId).actorRole(role).actorKind(kind).build());
    }

    /** Creates an alert with no relationships or personal details.
     * @param courseId optional reporting identifier
     * @return alert snapshot source
     */
    private ManualAlert alert(String courseId) {
        ManualAlert alert = new ManualAlert();
        alert.setId(ALERT_ID);
        alert.setOrganizationId(TestOrganizations.ORGANIZATION_ID);
        alert.setTitle("Exam reminder");
        alert.setMessage("Private student details must never be audited");
        alert.setRecipients(ManualAlertRecipients.ALL_COURSE);
        alert.setNoticesCount(1);
        alert.setCourseId(courseId);
        return alert;
    }

    /** Captures the single write to the shared recorder.
     * @return recorded contract
     */
    private AuditRecord recorded() {
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(recorder).record(captor.capture());
        return captor.getValue();
    }
}
