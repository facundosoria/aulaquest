package ar.edu.utn.frc.tup.p4.administration.services.llm.model.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.DeployModelRequestDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmFunction;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.llm.model.LlmModelStatus;
import ar.edu.utn.frc.tup.p4.administration.exceptions.llm.model.LlmModelException;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActor;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditActorKind;
import ar.edu.utn.frc.tup.p4.administration.services.audit.AuditInvocationContext;
import ar.edu.utn.frc.tup.p4.administration.services.audit.llm.LlmModelAuditor;
import ar.edu.utn.frc.tup.p4.administration.services.llm.model.LlmAdminClient;
import ar.edu.utn.frc.tup.p4.common.dtos.PageDto;
import ar.edu.utn.frc.tup.p4.common.dtos.PageQueryDto;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeErrorCode;
import ar.edu.utn.frc.tup.p4.common.exceptions.BackofficeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.when;

/**
 * Unit tests of {@link LlmModelServiceImpl}: null-safe listing and pure
 * delegation and audit coordination, including error propagation.
 */
@ExtendWith(MockitoExtension.class)
@Tag("unit")
@DisplayName("LlmModelServiceImpl")
class LlmModelServiceImplTest {

    /** Stable remote model identifier. */
    private static final UUID MODEL_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    /** Pre-captured audit context shared across mutation tests. */
    private static final AuditInvocationContext AUDIT_CONTEXT = AuditInvocationContext.builder()
            .organizationId(UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"))
            .actor(AuditActor.builder().actorId("admin-id").actorRole("ADMIN")
                    .actorKind(AuditActorKind.PERSON).build())
            .correlationId("request-1")
            .build();

    /** Remote administration client. */
    @Mock
    private LlmAdminClient client;

    /** Successful remote action auditor. */
    @Mock
    private LlmModelAuditor auditor;

    /** Service under test. */
    @InjectMocks
    private LlmModelServiceImpl service;

    /** Rejects extra audit calls, including any audit from read-only methods. */
    @AfterEach
    void verifyAuditInteractions() {
        verifyNoMoreInteractions(auditor);
    }

    /** Verifies getModels delegation and its observable result. */
    @Test
    @DisplayName("getModels returns the client list in T07 order inside the envelope with default size 10")
    void getModels_clientReturnsList_returnsEnvelopeKeepingOrder() {
        // GIVEN
        LlmModelDto first = sampleModel(LlmModelStatus.APPROVED);
        LlmModelDto second = sampleModel(LlmModelStatus.ACTIVE);
        List<LlmModelDto> models = List.of(second, first);
        when(client.listEvaluatorModels()).thenReturn(models);

        // WHEN
        PageDto<LlmModelDto> result = service.getModels(new PageQueryDto());

        // THEN
        assertEquals(List.of(second, first), result.getContent());
        assertEquals(0, result.getPage());
        assertEquals(10, result.getSize());
        assertEquals(2L, result.getTotalElements());
        assertEquals(1, result.getTotalPages());
        verify(client).listEvaluatorModels();
    }

    /** Verifies getModels delegation and its observable result. */
    @Test
    @DisplayName("getModels slices the client list with the requested page and size")
    void getModels_pageAndSizeRequested_returnsRequestedSlice() {
        // GIVEN
        List<LlmModelDto> models = List.of(sampleModel(LlmModelStatus.APPROVED),
                sampleModel(LlmModelStatus.ACTIVE), sampleModel(LlmModelStatus.PENDING_REVIEW));
        when(client.listEvaluatorModels()).thenReturn(models);

        // WHEN
        PageDto<LlmModelDto> result = service.getModels(PageQueryDto.builder().page(1).size(2).build());

        // THEN
        assertEquals(List.of(models.get(2)), result.getContent());
        assertEquals(3L, result.getTotalElements());
        assertEquals(2, result.getTotalPages());
    }

    /** Verifies getModels delegation and its observable result. */
    @Test
    @DisplayName("getModels returns an empty envelope when the client returns null")
    void getModels_clientReturnsNull_returnsEmptyEnvelope() {
        // GIVEN
        when(client.listEvaluatorModels()).thenReturn(null);

        // WHEN
        PageDto<LlmModelDto> result = service.getModels(new PageQueryDto());

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(0L, result.getTotalElements());
        assertEquals(0, result.getTotalPages());
    }

    /** Verifies getModels delegation and its observable result. */
    @Test
    @DisplayName("getModels returns an empty envelope when the client returns an empty list")
    void getModels_clientReturnsEmptyList_returnsEmptyEnvelope() {
        // GIVEN
        when(client.listEvaluatorModels()).thenReturn(List.of());

        // WHEN
        PageDto<LlmModelDto> result = service.getModels(new PageQueryDto());

        // THEN
        assertTrue(result.getContent().isEmpty());
        assertEquals(0L, result.getTotalElements());
    }

    /** Verifies getModels delegation and its observable result. */
    @Test
    @DisplayName("getModels propagates the upstream error even with valid paging")
    void getModels_clientThrows_propagatesException() {
        // GIVEN
        LlmModelException failure = new LlmModelException(HttpStatus.BAD_GATEWAY, "upstream down");
        when(client.listEvaluatorModels()).thenThrow(failure);

        // WHEN
        LlmModelException thrown = assertThrows(LlmModelException.class,
                () -> service.getModels(new PageQueryDto()));

        // THEN
        assertSame(failure, thrown);
    }

    /** Verifies getActiveModel delegation and its observable result. */
    @Test
    @DisplayName("getActiveModel returns the active model reported by the client")
    void getActiveModel_clientHasActiveModel_returnsIt() {
        // GIVEN
        LlmModelDto active = sampleModel(LlmModelStatus.ACTIVE);
        when(client.findActiveModel()).thenReturn(Optional.of(active));

        // WHEN
        Optional<LlmModelDto> result = service.getActiveModel();

        // THEN
        assertEquals(Optional.of(active), result);
    }

    /** Verifies getActiveModel delegation and its observable result. */
    @Test
    @DisplayName("getActiveModel returns empty when the client reports no active model")
    void getActiveModel_clientHasNoActiveModel_returnsEmpty() {
        // GIVEN
        when(client.findActiveModel()).thenReturn(Optional.empty());

        // WHEN
        Optional<LlmModelDto> result = service.getActiveModel();

        // THEN
        assertTrue(result.isEmpty());
    }

    /** Verifies activateModel delegation and its observable result. */
    @Test
    @DisplayName("activateModel delegates the id and returns the client result")
    void activateModel_validId_returnsClientResult() {
        // GIVEN
        LlmModelDto activated = sampleModel(LlmModelStatus.ACTIVE);
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.activateModel(MODEL_ID)).thenReturn(activated);

        // WHEN
        LlmModelDto result = service.activateModel(MODEL_ID);

        // THEN
        assertSame(activated, result);
        verify(client).activateModel(MODEL_ID);
        verify(auditor).captureContext();
        verify(auditor).activated(AUDIT_CONTEXT, MODEL_ID, null, null, activated);
    }

    /** Failed remote transitions never reach the auditor. */
    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"BAD_REQUEST", "NOT_FOUND", "CONFLICT", "SERVICE_UNAVAILABLE"})
    @DisplayName("activateModel propagates the client exception with its status and message")
    void activateModel_clientRejectsTransition_propagatesException(HttpStatus status) {
        // GIVEN
        String message = "Model " + MODEL_ID + " is not approved and cannot be activated";
        when(client.activateModel(MODEL_ID)).thenThrow(new LlmModelException(status, message));

        // WHEN
        LlmModelException exception = assertThrows(LlmModelException.class,
                () -> service.activateModel(MODEL_ID));

        // THEN
        assertEquals(status, exception.getStatusCode());
        assertEquals(message, exception.getReason());
        verify(auditor).captureContext();
    }

    /** Verifies deleteModel delegation and its observable result. */
    @Test
    @DisplayName("deleteModel delegates the id to the client")
    void deleteModel_validId_delegatesToClient() {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        // WHEN
        service.deleteModel(MODEL_ID);

        // THEN
        verify(auditor).captureContext();
        verify(client).deleteModel(MODEL_ID);
        verify(auditor).deleted(AUDIT_CONTEXT, MODEL_ID, null);
    }

    /** Verifies deployModel delegation and its observable result. */
    @Test
    @DisplayName("deployModel delegates the request and returns the client result")
    void deployModel_validRequest_returnsClientResult() {
        // GIVEN
        DeployModelRequestDto request = DeployModelRequestDto.builder()
                .credentialId(UUID.randomUUID())
                .modelName("claude-sonnet")
                .modelVersion("2026-06")
                .function(LlmFunction.EVALUATOR)
                .temperature(new BigDecimal("0.20"))
                .maxTokens(800)
                .build();
        LlmModelDto deployed = sampleModel(LlmModelStatus.PENDING_REVIEW);
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.deployModel(request)).thenReturn(deployed);

        // WHEN
        LlmModelDto result = service.deployModel(request);

        // THEN
        assertSame(deployed, result);
        verify(auditor).captureContext();
        verify(client).deployModel(request);
        verify(auditor).created(AUDIT_CONTEXT, deployed, request.getCredentialId());
    }

    /** Pre-read failures never prevent the remote mutation. */
    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"NOT_FOUND", "SERVICE_UNAVAILABLE"})
    @DisplayName("activateModel tolerates a failed pre-read")
    void activateModel_preReadFails_stillMutatesAndAudits(HttpStatus status) {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.listEvaluatorModels()).thenThrow(new LlmModelException(status, "Unavailable"));
        LlmModelDto after = sampleModel(LlmModelStatus.ACTIVE);
        when(client.activateModel(MODEL_ID)).thenReturn(after);
        // WHEN
        service.activateModel(MODEL_ID);
        // THEN
        verify(auditor).captureContext();
        verify(client).activateModel(MODEL_ID);
        verify(auditor).activated(AUDIT_CONTEXT, MODEL_ID, null, null, after);
    }

    /** Pre-read failures never prevent the remote mutation. */
    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"NOT_FOUND", "SERVICE_UNAVAILABLE"})
    @DisplayName("deleteModel tolerates a failed pre-read")
    void deleteModel_preReadFails_stillMutatesAndAudits(HttpStatus status) {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.listEvaluatorModels()).thenThrow(new LlmModelException(status, "Unavailable"));

        // WHEN
        service.deleteModel(MODEL_ID);
        // THEN
        verify(auditor).captureContext();
        verify(client).deleteModel(MODEL_ID);
        verify(auditor).deleted(AUDIT_CONTEXT, MODEL_ID, null);
    }

    /** Metadata must be captured before T07 changes the active model. */
    @Test
    @DisplayName("Activation audits only after remote success")
    void activateModel_knownModels_auditsPriorMetadata() {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        LlmModelDto before = sampleModel(LlmModelStatus.APPROVED);
        LlmModelDto previous = sampleModel(LlmModelStatus.ACTIVE);
        previous.setId(UUID.randomUUID());
        LlmModelDto after = sampleModel(LlmModelStatus.ACTIVE);
        when(client.listEvaluatorModels()).thenReturn(List.of(previous, before));
        when(client.activateModel(MODEL_ID)).thenReturn(after);
        // WHEN
        service.activateModel(MODEL_ID);
        // THEN
        InOrder order = inOrder(client, auditor);
        order.verify(auditor).captureContext();
        order.verify(client).listEvaluatorModels();
        order.verify(client).activateModel(MODEL_ID);
        order.verify(auditor).activated(AUDIT_CONTEXT, MODEL_ID, before, previous, after);
        order.verifyNoMoreInteractions();
    }

    /** Replaying an active model must not create an audit entry. */
    @Test
    @DisplayName("Activation replay does not record a no-op")
    void activateModel_alreadyActive_doesNotAudit() {
        // GIVEN
        LlmModelDto active = sampleModel(LlmModelStatus.ACTIVE);
        when(client.listEvaluatorModels()).thenReturn(List.of(active));
        when(client.activateModel(MODEL_ID)).thenReturn(active);
        // WHEN
        service.activateModel(MODEL_ID);
        // THEN
        verify(client).activateModel(MODEL_ID);
        verify(auditor).captureContext();
    }

    /** Successful deletion retains the prior model metadata. */
    @Test
    @DisplayName("Deletion audits only after remote success")
    void deleteModel_knownModel_auditsPriorMetadata() {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        LlmModelDto before = sampleModel(LlmModelStatus.APPROVED);
        when(client.listEvaluatorModels()).thenReturn(List.of(before));
        // WHEN
        service.deleteModel(MODEL_ID);
        // THEN
        InOrder order = inOrder(client, auditor);
        order.verify(auditor).captureContext();
        order.verify(client).listEvaluatorModels();
        order.verify(client).deleteModel(MODEL_ID);
        order.verify(auditor).deleted(AUDIT_CONTEXT, MODEL_ID, before);
        order.verifyNoMoreInteractions();
    }

    /** Missing remote resources leave no audit entry. */
    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"BAD_REQUEST", "NOT_FOUND", "CONFLICT", "SERVICE_UNAVAILABLE"})
    @DisplayName("Deletion errors propagate without audit")
    void deleteModel_remoteNotFound_doesNotAudit(HttpStatus status) {
        // GIVEN
        LlmModelException failure = new LlmModelException(status, "Deletion rejected");
        doThrow(failure).when(client).deleteModel(MODEL_ID);
        // WHEN
        LlmModelException thrown = assertThrows(LlmModelException.class, () -> service.deleteModel(MODEL_ID));
        // THEN
        assertSame(failure, thrown);
        verify(auditor).captureContext();
    }

    /** Rejected deployments must not record a creation. */
    @ParameterizedTest
    @EnumSource(value = HttpStatus.class, names = {"BAD_REQUEST", "NOT_FOUND", "CONFLICT", "SERVICE_UNAVAILABLE"})
    @DisplayName("Deployment errors propagate without audit")
    void deployModel_remoteError_doesNotAudit(HttpStatus status) {
        // GIVEN
        DeployModelRequestDto request = DeployModelRequestDto.builder().build();
        LlmModelException failure = new LlmModelException(status, "Deployment rejected");
        when(client.deployModel(request)).thenThrow(failure);
        // WHEN
        LlmModelException thrown = assertThrows(LlmModelException.class, () -> service.deployModel(request));
        // THEN
        assertSame(failure, thrown);
        verify(auditor).captureContext();
    }

    /** A non-active target must be audited even without a prior active model. */
    @Test
    @DisplayName("Activation without a previous active model records the target")
    void activateModel_noPreviousActive_auditsTarget() {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        LlmModelDto before = sampleModel(LlmModelStatus.APPROVED);
        LlmModelDto after = sampleModel(LlmModelStatus.ACTIVE);
        when(client.listEvaluatorModels()).thenReturn(List.of(before));
        when(client.activateModel(MODEL_ID)).thenReturn(after);
        // WHEN
        service.activateModel(MODEL_ID);
        // THEN
        verify(auditor).captureContext();
        verify(auditor).activated(AUDIT_CONTEXT, MODEL_ID, before, null, after);
    }

    /** Unknown target metadata does not veto a successful activation. */
    @Test
    @DisplayName("Activation with an unrelated model uses only available metadata")
    void activateModel_targetNotListed_auditsRemoteSuccess() {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        LlmModelDto other = sampleModel(LlmModelStatus.APPROVED);
        other.setId(UUID.randomUUID());
        LlmModelDto after = sampleModel(LlmModelStatus.ACTIVE);
        when(client.listEvaluatorModels()).thenReturn(List.of(other));
        when(client.activateModel(MODEL_ID)).thenReturn(after);
        // WHEN
        service.activateModel(MODEL_ID);
        // THEN
        verify(auditor).captureContext();
        verify(auditor).activated(AUDIT_CONTEXT, MODEL_ID, null, null, after);
    }

    /** A null pre-read is treated as unavailable optional metadata. */
    @Test
    @DisplayName("Deletion accepts a null pre-read result")
    void deleteModel_nullPreRead_auditsKnownId() {
        // GIVEN
        when(auditor.captureContext()).thenReturn(AUDIT_CONTEXT);
        when(client.listEvaluatorModels()).thenReturn(null);
        // WHEN
        service.deleteModel(MODEL_ID);
        // THEN
        verify(auditor).captureContext();
        verify(client).deleteModel(MODEL_ID);
        verify(auditor).deleted(AUDIT_CONTEXT, MODEL_ID, null);
    }

    /** Fails fast before calling T07 when organization context is absent. */
    @Test
    @DisplayName("deployModel aborts before calling T07 when organization is missing")
    void deployModel_missingOrganization_abortsBeforeClient() {
        // GIVEN
        BackofficeException failure = new BackofficeException(
                HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED, Map.of(), "Missing organization");
        when(auditor.captureContext()).thenThrow(failure);
        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.deployModel(DeployModelRequestDto.builder().build()));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(client);
    }

    /** Fails fast before calling T07 when organization context is absent. */
    @Test
    @DisplayName("activateModel aborts before calling T07 when organization is missing")
    void activateModel_missingOrganization_abortsBeforeClient() {
        // GIVEN
        BackofficeException failure = new BackofficeException(
                HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED, Map.of(), "Missing organization");
        when(auditor.captureContext()).thenThrow(failure);
        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.activateModel(MODEL_ID));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(client);
    }

    /** Fails fast before calling T07 when organization context is absent. */
    @Test
    @DisplayName("deleteModel aborts before calling T07 when organization is missing")
    void deleteModel_missingOrganization_abortsBeforeClient() {
        // GIVEN
        BackofficeException failure = new BackofficeException(
                HttpStatus.FORBIDDEN, BackofficeErrorCode.ORGANIZATION_REQUIRED, Map.of(), "Missing organization");
        when(auditor.captureContext()).thenThrow(failure);
        // WHEN
        BackofficeException thrown = assertThrows(BackofficeException.class,
                () -> service.deleteModel(MODEL_ID));
        // THEN
        assertSame(failure, thrown);
        verifyNoInteractions(client);
    }

    /** Builds the remote model fixture.
     * @param status lifecycle state
     * @return model fixture
     */
    private LlmModelDto sampleModel(LlmModelStatus status) {
        return LlmModelDto.builder()
                .id(MODEL_ID)
                .modelName("claude-sonnet")
                .modelVersion("2026-06")
                .function(LlmFunction.EVALUATOR)
                .status(status)
                .build();
    }
}
