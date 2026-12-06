package ar.edu.utn.frc.tup.p4.administration.services.audit.llm;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmFunction;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditCorrelationResolver;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditRecord;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditSnapshotSanitizer;
import ar.edu.utn.frc.tup.p4.administration.services.audit.FacadeAuditWriter;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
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

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Verifies safe model snapshots and trusted actor metadata. */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LLM model audit records")
class LlmModelAuditorTest {

    /** Stable remote resource identifier. */
    private static final UUID MODEL_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    /** Previous active identifier. */
    private static final UUID PREVIOUS_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    /** Safe credential reference. */
    private static final UUID CREDENTIAL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    /** Configured output limit. */
    private static final int MAX_TOKENS = 800;
    /** Independent facade transaction writer. */
    @Mock
    private FacadeAuditWriter writer;
    /** Trusted actor identity policy. */
    @Mock
    private AuditActorResolver actorResolver;
    /** Trusted request correlation. */
    @Mock
    private AuditCorrelationResolver correlationResolver;
    /** Component under test. */
    @InjectMocks
    private LlmModelAuditor auditor;

    /** Installs organization and actor context. */
    @BeforeEach
    void setUp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(OrganizationContext.ORGANIZATION_HEADER, TestOrganizations.ORGANIZATION_ID.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        when(actorResolver.current()).thenReturn(AuditActor.builder()
                .actorId("admin-id").actorRole("ADMIN").actorKind(AuditActorKind.PERSON).build());
        when(correlationResolver.current()).thenReturn("request-1");
    }

    /** Prevents request context leaking between tests. */
    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    /** Guards safe fields and the output-limit masking exemption. */
    @Test
    @DisplayName("Creation preserves max_tokens and only safe plain fields")
    void created_deployedModel_recordsSafeSnapshot() {
        // GIVEN
        LlmModelDto model = model(LlmModelStatus.APPROVED);
        // WHEN
        auditor.created(model, CREDENTIAL_ID);
        // THEN
        AuditRecord record = recorded("LLM_MODEL_CREATED");
        assertNull(record.getOldValue());
        Map<String, Object> expected = Map.of("id", MODEL_ID.toString(), "provider", "anthropic",
                "model_name", "claude-sonnet", "model_version", "2026-06", "function", "EVALUATOR",
                "status", "APPROVED", "temperature", new BigDecimal("0.20"),
                "max_tokens", MAX_TOKENS, "credential_id", CREDENTIAL_ID.toString());
        assertEquals(expected, record.getNewValue());
        AuditSnapshotSanitizer sanitizer = new AuditSnapshotSanitizer();
        assertEquals(MAX_TOKENS, sanitizer.sanitizeMap(expected, "new_value").get("max_tokens"));
    }

    /** Checks target history and displaced active metadata. */
    @Test
    @DisplayName("Activation captures target and previous active model")
    void activated_knownModels_recordsBeforeAndAfter() {
        // GIVEN
        LlmModelDto previous = model(LlmModelStatus.ACTIVE);
        previous.setId(PREVIOUS_ID);
        LlmModelDto after = model(LlmModelStatus.ACTIVE);
        after.setModelName("renamed-by-upstream");
        // WHEN
        auditor.activated(MODEL_ID, model(LlmModelStatus.APPROVED), previous, after);
        // THEN
        AuditRecord record = recorded("LLM_MODEL_ACTIVATED");
        assertEquals(Map.of("id", MODEL_ID.toString(), "status", "APPROVED",
                "previous_active_model_id", PREVIOUS_ID.toString(),
                "previous_active_label", "claude-sonnet 2026-06 (anthropic)"), record.getOldValue());
        assertEquals(Map.of("id", MODEL_ID.toString(), "status", "ACTIVE"), record.getNewValue());
    }

    /** Failed pre-reads must not fabricate prior lifecycle values. */
    @Test
    @DisplayName("Activation accepts unavailable prior metadata")
    void activated_missingPreRead_recordsNullPriorFields() {
        // GIVEN
        LlmModelDto after = model(LlmModelStatus.ACTIVE);
        // WHEN
        auditor.activated(MODEL_ID, null, null, after);
        // THEN
        AuditRecord record = recorded("LLM_MODEL_ACTIVATED");
        Map<?, ?> before = (Map<?, ?>) record.getOldValue();
        assertEquals(MODEL_ID.toString(), before.get("id"));
        assertNull(before.get("status"));
        assertNull(before.get("previous_active_model_id"));
        assertNull(before.get("previous_active_label"));
        assertEquals(4, before.size());
    }

    /** Deletion retains safe prior settings and display identity. */
    @Test
    @DisplayName("Deletion retains the full pre-read snapshot")
    void deleted_knownModel_recordsOldSnapshotOnly() {
        // GIVEN
        LlmModelDto before = model(LlmModelStatus.APPROVED);
        // WHEN
        auditor.deleted(MODEL_ID, before);
        // THEN
        AuditRecord record = recorded("LLM_MODEL_DELETED");
        assertNull(record.getNewValue());
        assertEquals(Map.of("id", MODEL_ID.toString(), "provider", "anthropic",
                "model_name", "claude-sonnet", "model_version", "2026-06", "function", "EVALUATOR",
                "status", "APPROVED", "temperature", new BigDecimal("0.20"),
                "max_tokens", MAX_TOKENS), record.getOldValue());
    }

    /** Metadata outages cannot invalidate a successful remote deletion. */
    @Test
    @DisplayName("Deletion without metadata uses a readable fallback")
    void deleted_missingPreRead_recordsKnownIdAndFallbackKey() {
        // GIVEN
        // WHEN
        auditor.deleted(MODEL_ID, null);
        // THEN
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(writer).write(captor.capture());
        AuditRecord record = captor.getValue();
        assertEquals("LLM_MODEL_DELETED", record.getEventType());
        assertTrue(record.getEntityKey().startsWith("unknown/model-"));
        assertEquals(MODEL_ID.toString(), ((Map<?, ?>) record.getOldValue()).get("id"));
        assertNull(record.getNewValue());
    }

    /** T07 omits version and inference settings in its current contract. */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    @DisplayName("Creation accepts absent optional remote metadata")
    void created_missingMetadata_preservesNulls(String metadata) {
        // GIVEN
        LlmModelDto model = LlmModelDto.builder().id(MODEL_ID)
                .provider(metadata).modelName(metadata).modelVersion(metadata).build();
        // WHEN
        auditor.created(model, CREDENTIAL_ID);
        // THEN
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(writer).write(captor.capture());
        AuditRecord record = captor.getValue();
        assertTrue(record.getEntityKey().endsWith("@unknown"));
        Map<?, ?> snapshot = (Map<?, ?>) record.getNewValue();
        assertNull(snapshot.get("function"));
        assertNull(snapshot.get("status"));
        assertNull(snapshot.get("max_tokens"));
        assertEquals(CREDENTIAL_ID.toString(), snapshot.get("credential_id"));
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
    void activated_capturedContextAfterRequestCleared_retainsCapturedMetadata() {
        // GIVEN
        AuditInvocationContext context = auditor.captureContext();
        RequestContextHolder.resetRequestAttributes();
        LlmModelDto before = model(LlmModelStatus.APPROVED);
        LlmModelDto after = model(LlmModelStatus.ACTIVE);
        // WHEN
        auditor.activated(context, MODEL_ID, before, null, after);
        // THEN
        recorded("LLM_MODEL_ACTIVATED");
    }

    /** Captures one write and checks common metadata.
     * @param eventType expected action
     * @return captured audit contract
     */
    private AuditRecord recorded(String eventType) {
        ArgumentCaptor<AuditRecord> captor = ArgumentCaptor.forClass(AuditRecord.class);
        verify(writer).write(captor.capture());
        AuditRecord record = captor.getValue();
        assertEquals(eventType, record.getEventType());
        assertEquals("LLM_MODEL", record.getEntityType());
        assertEquals("anthropic/claude-sonnet@2026-06", record.getEntityKey());
        assertEquals("claude-sonnet 2026-06 (anthropic)", record.getEntityLabel());
        assertEquals(TestOrganizations.ORGANIZATION_ID, record.getOrganizationId());
        assertEquals("admin-id", record.getActorId());
        assertEquals("ADMIN", record.getActorRole());
        assertEquals(AuditActorKind.PERSON, record.getActorKind());
        assertEquals("request-1", record.getCorrelationId());
        assertNull(record.getActorName());
        assertNull(record.getCourseId());
        return record;
    }

    /** Builds safe remote display metadata.
     * @param status lifecycle state
     * @return model fixture
     */
    private LlmModelDto model(LlmModelStatus status) {
        return LlmModelDto.builder().id(MODEL_ID).provider("anthropic")
                .modelName("claude-sonnet").modelVersion("2026-06")
                .function(LlmFunction.EVALUATOR).status(status)
                .temperature(new BigDecimal("0.20")).maxTokens(MAX_TOKENS).build();
    }
}
