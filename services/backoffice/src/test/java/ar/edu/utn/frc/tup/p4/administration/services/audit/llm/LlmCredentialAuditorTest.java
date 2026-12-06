package ar.edu.utn.frc.tup.p4.administration.services.audit.llm;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.CreateProviderCredentialRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.provider.ProviderCredentialSummaryDto;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.FacadeAuditWriter;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.LlmProviderClient;
import ar.edu.utn.frc.tup.p4.administration.services.llm.provider.impl.LlmProviderServiceImpl;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies safe credential metadata and exclusion of request secrets. */
@Tag("unit")
@DisplayName("LLM credential audit records")
@ExtendWith(MockitoExtension.class)
class LlmCredentialAuditorTest {

    /** Stable identifier used by the readable fallback. */
    private static final UUID CREDENTIAL_ID = UUID.fromString("abcdef12-0000-0000-0000-000000000001");
    /** Raw secret that must never reach any audit field or log. */
    private static final String SECRET = "sk-SECRET-123";
    /** Configuration value that must also stay outside audit records. */
    private static final String CONFIGURATION = "private-configuration-value";
    /** Isolated short-transaction writer. */
    @Mock
    private FacadeAuditWriter writer;
    /** Shared actor identity policy. */
    @Mock
    private AuditActorResolver actorResolver;
    /** Shared trusted correlation policy. */
    @Mock
    private AuditCorrelationResolver correlationResolver;
    /** Remote client for the composed secret regression. */
    @Mock
    private LlmProviderClient client;
    /** Credential-specific record builder. */
    @InjectMocks
    private LlmCredentialAuditor auditor;

    /** Supplies the same trusted organization and actor as the endpoints. */
    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(actorResolver.current()).thenReturn(AuditActor.builder().actorId("admin-id")
                .actorRole("ADMIN").actorKind(AuditActorKind.PERSON).build());
        when(correlationResolver.current()).thenReturn("request-1");
    }

    /** Prevents request identity leaking into other tests. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Exercises the real service-to-auditor boundary with sensitive input.
     * @throws JsonProcessingException if the audit record cannot serialize
     */
    @Test
    @DisplayName("Create excludes secrets and configuration from every field and log")
    void created_sensitiveRequest_recordsOnlySummaryMetadata() throws JsonProcessingException {
        // GIVEN
        CreateProviderCredentialRequestDto request = CreateProviderCredentialRequestDto.builder()
                .providerKey("openai").displayName("Primary masked alias")
                .configuration(Map.of("endpoint", CONFIGURATION, "api_key", SECRET))
                .secrets(Map.of("api_key", SECRET)).build();
        ProviderCredentialSummaryDto summary = summary();
        when(client.createProviderCredential(request)).thenReturn(summary);
        LlmProviderServiceImpl service = new LlmProviderServiceImpl(client, auditor);
        Logger logger = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            // WHEN
            service.createCredential(request);
            // THEN
            AuditRecord record = recorded();
            assertEquals("LLM_CREDENTIAL_CREATED", record.getEventType());
            assertNull(record.getOldValue());
            assertEquals(Map.of("credential_id", CREDENTIAL_ID.toString(), "provider_key", "openai",
                    "display_name", "Primary masked alias", "status", "ACTIVE", "credentials_provided", true),
                    record.getNewValue());
            assertIdentity(record);
            String json = new ObjectMapper().writeValueAsString(record);
            assertFalse(json.contains(SECRET));
            assertFalse(json.contains(CONFIGURATION));
            assertFalse(json.contains("configuration"));
            assertFalse(json.contains("api_key"));
            assertFalse(logs.list.stream().anyMatch(event -> event.getFormattedMessage().contains(SECRET)
                    || event.getFormattedMessage().contains(CONFIGURATION)));
        } finally {
            logger.detachAppender(logs);
            logs.stop();
        }
    }

    /** Deletion retains only the pre-read safe metadata. */
    @Test
    @DisplayName("Delete records previous metadata and only the disabled status after")
    void deleted_knownCredential_recordsBeforeAndAfter() {
        // GIVEN
        ProviderCredentialSummaryDto summary = summary();
        // WHEN
        auditor.deleted(CREDENTIAL_ID, summary);
        // THEN
        AuditRecord record = recorded();
        assertEquals("LLM_CREDENTIAL_DELETED", record.getEventType());
        assertEquals(Map.of("credential_id", CREDENTIAL_ID.toString(), "provider_key", "openai",
                "display_name", "Primary masked alias", "status", "ACTIVE"), record.getOldValue());
        assertEquals(Map.of("status", "DISABLED"), record.getNewValue());
        assertIdentity(record);
    }

    /** Missing metadata uses a short ID without inventing old values. */
    @Test
    @DisplayName("Delete without metadata uses a readable short identifier")
    void deleted_missingSummary_usesFallbackKey() {
        // GIVEN
        ProviderCredentialSummaryDto summary = null;
        // WHEN
        auditor.deleted(CREDENTIAL_ID, summary);
        // THEN
        AuditRecord record = recorded();
        assertEquals("credential/ABCDEF12", record.getEntityKey());
        assertNull(record.getEntityLabel());
        assertNull(record.getOldValue());
        assertEquals(Map.of("status", "DISABLED"), record.getNewValue());
    }

    /** Blank metadata must not make a successful remote action unauditable. */
    @ParameterizedTest
    @CsvSource(value = {"NULL,Primary", "'',Primary", "' ',Primary", "openai,NULL", "openai,''", "openai,' '"},
            nullValues = "NULL")
    @DisplayName("Incomplete metadata uses the fallback without exposing null text")
    void deleted_incompleteMetadata_usesFallbackKey(String provider, String displayName) {
        // GIVEN
        ProviderCredentialSummaryDto summary = summary();
        summary.setProviderKey(provider);
        summary.setDisplayName(displayName);
        summary.setStatus(null);
        // WHEN
        auditor.deleted(CREDENTIAL_ID, summary);
        // THEN
        AuditRecord record = recorded();
        assertEquals("credential/ABCDEF12", record.getEntityKey());
        assertEquals(displayName == null || displayName.isBlank() ? null : displayName,
                record.getEntityLabel());
    }

    /** Fails fast when organization context is absent before remote mutations. */
    @Test
    @DisplayName("Missing organization context fails fast inside captureContext")
    void captureContext_missingOrganization_throwsForbidden() {
        // GIVEN
        RequestContextHolder.resetRequestAttributes();
        reset(actorResolver, correlationResolver);
        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class, () -> auditor.captureContext());
        // THEN
        assertEquals(BackofficeErrorCode.ORGANIZATION_REQUIRED, thrown.getErrorCode());
        verifyNoInteractions(writer, actorResolver, correlationResolver);
    }

    /** Uses pre-captured context even when thread-locals are later cleared. */
    @Test
    @DisplayName("Pre-captured context stays valid after clearing request attributes")
    void created_capturedContextAfterRequestCleared_retainsCapturedMetadata() {
        // GIVEN
        AuditInvocationContext context = auditor.captureContext();
        RequestContextHolder.resetRequestAttributes();
        // WHEN
        auditor.created(context, summary());
        // THEN
        assertIdentity(recorded());
    }

    /** Builds the safe upstream summary, never a request snapshot.
     * @return upstream metadata fixture
     */
    private ProviderCredentialSummaryDto summary() {
        return ProviderCredentialSummaryDto.builder().credentialId(CREDENTIAL_ID).providerKey("openai")
                .displayName("Primary masked alias").status("ACTIVE").build();
    }

    /** Captures the single row sent through the facade writer.
     * @return built record
     */
    private AuditRecord recorded() {
        ArgumentCaptor<AuditRecord> capture = ArgumentCaptor.forClass(AuditRecord.class);
        verify(writer).write(capture.capture());
        return capture.getValue();
    }

    /** Checks the shared tenant, identity and human-readable resource contract.
     * @param record captured record
     */
    private void assertIdentity(AuditRecord record) {
        assertEquals(TestOrganizations.ORGANIZATION_ID, record.getOrganizationId());
        assertEquals("LLM_CREDENTIAL", record.getEntityType());
        assertEquals("openai/Primary masked alias", record.getEntityKey());
        assertEquals("Primary masked alias", record.getEntityLabel());
        assertEquals("admin-id", record.getActorId());
        assertEquals("ADMIN", record.getActorRole());
        assertEquals(AuditActorKind.PERSON, record.getActorKind());
        assertEquals("request-1", record.getCorrelationId());
        assertNull(record.getActorName());
        assertNull(record.getCourseId());
    }
}
