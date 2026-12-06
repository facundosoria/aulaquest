package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegration;
import ar.edu.utn.frc.tup.p4.administration.entities.GitIntegrationStatus;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.junit.jupiter.api.AfterEach;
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

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies Git audit allowlists and trusted flow attribution. */
@Tag("unit")
@DisplayName("Git integration audit records")
@ExtendWith(MockitoExtension.class)
class GitIntegrationAuditorTest {

    /** Tenant retained in the verified installation flow. */
    private static final UUID ORGANIZATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Human-readable GitHub organization. */
    private static final String ORGANIZATION = "challenge-templates-dev";

    /** Identified administrator who initiated the flow. */
    private static final String ADMIN = "admin-1";

    /** Secret installation identifier deliberately excluded from records. */
    private static final long INSTALLATION_ID = 12345678L;

    /** Transactional append-only writer. */
    @Mock
    private AuditRecorder recorder;

    /** Shared actor policy. */
    @Mock
    private AuditActorResolver actorResolver;

    /** Shared request correlation policy. */
    @Mock
    private AuditCorrelationResolver correlationResolver;

    /** Auditor under test. */
    @InjectMocks
    private GitIntegrationAuditor auditor;

    /** Clears synthetic request attributes after each test. */
    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Checks the complete switch record and its strict payload allowlist. */
    @Test
    @DisplayName("Switch changes use current identity and exclude installation metadata")
    void enabledChanged_disabled_recordsOnlyEnabledAndStatus() {
        // GIVEN
        when(actorResolver.current()).thenReturn(AuditActor.builder()
                .actorId(ADMIN).actorRole("ADMIN").actorKind(AuditActorKind.PERSON).build());
        when(correlationResolver.current()).thenReturn("request-1");
        // WHEN
        auditor.enabledChanged(integration(false), true);
        // THEN
        assertEquals(AuditRecord.builder().organizationId(ORGANIZATION_ID)
                .eventType(AuditActions.GIT_INTEGRATION_CHANGED).entityType(AuditEntityTypes.GIT_INTEGRATION)
                .entityKey("github").entityLabel(ORGANIZATION)
                .actorId(ADMIN).actorRole("ADMIN").actorKind(AuditActorKind.PERSON)
                .correlationId("request-1")
                .oldValue(Map.of("enabled", true, "status", "ACTIVE"))
                .newValue(Map.of("enabled", false, "status", "ACTIVE")).build(), recorded());
    }

    /** Verifies callback attribution without authentication or tenant headers. */
    @Test
    @DisplayName("First completion attributes the callback to its initiating administrator")
    void installationCompleted_firstInstallation_recordsFlowActorAndSafePayload() {
        // GIVEN
        GitIntegration integration = integration(true);
        // WHEN
        auditor.installationCompleted(integration, null, ADMIN);
        // THEN
        AuditRecord record = recorded();
        assertEquals(AuditRecord.builder().organizationId(ORGANIZATION_ID)
                .eventType(AuditActions.GIT_INTEGRATION_CHANGED).entityType(AuditEntityTypes.GIT_INTEGRATION)
                .entityKey("github").entityLabel(ORGANIZATION)
                .actorId(ADMIN).actorRole("ADMIN").actorKind(AuditActorKind.PERSON)
                .newValue(Map.of("enabled", true, "status", "ACTIVE",
                        "organization", ORGANIZATION, "installation_linked", true)).build(), record);
        verifyNoInteractions(actorResolver);
    }

    /** Captures plain values before the managed entity is mutated. */
    @Test
    @DisplayName("Relinking preserves the prior organization snapshot without secrets")
    void installationCompleted_relinked_keepsDetachedBeforeSnapshot() {
        // GIVEN
        GitIntegration integration = integration(false);
        Map<String, Object> before = GitIntegrationAuditor.installationSnapshot(integration);
        integration.setOrganization("new-organization");
        // WHEN
        auditor.installationCompleted(integration, before, ADMIN);
        // THEN
        AuditRecord record = recorded();
        assertEquals(Map.of("enabled", false, "status", "ACTIVE", "organization", ORGANIZATION), record.getOldValue());
        assertEquals(Map.of("enabled", false, "status", "ACTIVE", "organization", "new-organization",
                "installation_linked", true), record.getNewValue());
        assertEquals("new-organization", record.getEntityLabel());
    }

    /** Missing flow identity falls back to the shared resolver.
     * @param requestedBy absent or blank flow initiator
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    @DisplayName("Missing flow initiator uses shared SYSTEM fallback")
    void installationCompleted_missingInitiator_recordsSystem(String requestedBy) {
        // GIVEN
        when(actorResolver.current()).thenReturn(AuditActor.builder().actorKind(AuditActorKind.SYSTEM).build());
        // WHEN
        auditor.installationCompleted(integration(true), null, requestedBy);
        // THEN
        AuditRecord record = recorded();
        assertEquals(AuditActorKind.SYSTEM, record.getActorKind());
        assertNull(record.getActorId());
        assertNull(record.getActorRole());
        assertNull(record.getActorName());
    }

    /** Keeps legacy system initiators out of the person role. */
    @Test
    @DisplayName("A system flow initiator is not assigned an administrator role")
    void installationCompleted_systemInitiator_recordsSystemWithoutRole() {
        // GIVEN
        GitIntegration integration = integration(true);
        // WHEN
        auditor.installationCompleted(integration, null, "SYSTEM");
        // THEN
        AuditRecord record = recorded();
        assertEquals(AuditActorKind.SYSTEM, record.getActorKind());
        assertNull(record.getActorRole());
    }

    /** Assigns the MS role when a service initiates the flow. */
    @Test
    @DisplayName("A service flow initiator receives the MS role")
    void installationCompleted_serviceInitiator_recordsServiceWithMsRole() {
        // GIVEN
        GitIntegration integration = integration(true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE, "service");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        // WHEN
        auditor.installationCompleted(integration, null, "service-id");
        // THEN
        AuditRecord record = recorded();
        assertEquals(AuditActorKind.SERVICE, record.getActorKind());
        assertEquals("service-id", record.getActorId());
        assertEquals("MS", record.getActorRole());
    }

    /** Trims leading and trailing whitespace around persisted flow initiators. */
    @Test
    @DisplayName("A padded flow initiator is trimmed before persistence")
    void installationCompleted_paddedInitiator_trimsActorId() {
        // GIVEN
        GitIntegration integration = integration(true);
        // WHEN
        auditor.installationCompleted(integration, null, "  " + ADMIN + "  ");
        // THEN
        AuditRecord record = recorded();
        assertEquals(AuditActorKind.PERSON, record.getActorKind());
        assertEquals(ADMIN, record.getActorId());
        assertEquals("ADMIN", record.getActorRole());
    }

    /** Local write failure must propagate to the enclosing transaction. */
    @Test
    @DisplayName("Audit storage failure propagates from callback recording")
    void installationCompleted_recorderFailure_propagatesException() {
        // GIVEN
        IllegalStateException failure = new IllegalStateException("Audit storage unavailable");
        doThrow(failure).when(recorder).record(any(AuditRecord.class));
        // WHEN
        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> auditor.installationCompleted(integration(true), null, ADMIN));
        // THEN
        assertSame(failure, thrown);
    }

    /** Builds source metadata containing values that must never be audited.
     * @param enabled current integration switch
     * @return organization integration
     */
    private GitIntegration integration(boolean enabled) {
        return GitIntegration.builder().organizationId(ORGANIZATION_ID).organization(ORGANIZATION)
                .enabled(enabled).status(GitIntegrationStatus.ACTIVE).installationId(INSTALLATION_ID)
                .apiBaseUrl("https://example.invalid/state-value").build();
    }

    /** Captures the single append request.
     * @return exact audit contract
     */
    private AuditRecord recorded() {
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(recorder).record(captor.capture());
        return captor.getValue();
    }
}
