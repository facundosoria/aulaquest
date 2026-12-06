package com.utn.socialnotifications.chat.retention.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.security.ReviewerSecurityResolver;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.retention.dto.AnonymizationTrackingResponse;
import com.utn.socialnotifications.chat.retention.dto.AnonymizeRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.ExtendRetentionBatchRequest;
import com.utn.socialnotifications.chat.retention.dto.RetentionBatchResponse;
import com.utn.socialnotifications.chat.retention.exception.AnonymizationConfirmationRequiredException;
import com.utn.socialnotifications.chat.retention.exception.InvalidRetentionDateException;
import com.utn.socialnotifications.chat.retention.exception.RetentionBatchAlreadyResolvedException;
import com.utn.socialnotifications.chat.retention.exception.RetentionBatchNotFoundException;
import com.utn.socialnotifications.chat.retention.exception.RetentionReasonRequiredException;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.service.RetentionBatchService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Controller-level tests for admin retention decision tray endpoint (HU 5/5 - T01, T02, RF-NFR-10).
 */
@DisplayName("HU 5/5 / T01 & T02 — Retention batch tray controller suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionBatchControllerTest {

    private RetentionBatchService retentionBatchService;
    private ReviewerSecurityResolver securityResolver;
    private OrganizationResourceGuard organizationGuard;
    private MockMvc mockMvc;
    private ObjectMapper objectMapper;

    private UUID adminUserId;
    private UUID profUserId;
    private UUID studentUserId;
    private UUID organizationId;
    private UUID courseId;
    private UUID batchId;

    @BeforeEach
    void setUp() {
        retentionBatchService = mock(RetentionBatchService.class);
        securityResolver = new ReviewerSecurityResolver();
        organizationGuard = mock(OrganizationResourceGuard.class);
        organizationId = UUID.randomUUID();
        when(organizationGuard.currentOrganizationId()).thenReturn(organizationId);
        when(retentionBatchService.organizationOf(any())).thenReturn(Optional.of(organizationId));
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

        final RetentionBatchController controller = new RetentionBatchController(
                retentionBatchService, securityResolver, organizationGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new ConversationExceptionHandler(), new RetentionExceptionHandler())
                .build();

        adminUserId = UUID.randomUUID();
        profUserId = UUID.randomUUID();
        studentUserId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        batchId = UUID.randomUUID();
    }

    @Test
    @DisplayName("1. Empty list: returns 200 OK with empty content page for ADMIN")
    void getBatchesEmptyListSuccess() throws Exception {
        when(retentionBatchService.getBatches(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/batches")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("2. Single batch: returns correct batch metadata without message content (BR-03)")
    void getBatchesSingleBatchSuccess() throws Exception {
        final Instant retentionUntil = Instant.parse("2026-10-15T10:00:00Z");
        final Instant pendingSince = Instant.parse("2026-10-15T10:00:00Z");
        final RetentionBatchResponse response = new RetentionBatchResponse(
                batchId,
                courseId,
                "STUDENT_TEACHER",
                RetentionClass.ACADEMIC,
                retentionUntil,
                RetentionStatus.PENDIENTE_DE_DECISION,
                pendingSince,
                42L,
                "4 días",
                4L
        );

        when(retentionBatchService.getBatches(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/chat/retention/batches")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].batch_id").value(batchId.toString()))
                .andExpect(jsonPath("$.content[0].course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.content[0].channel_type").value("STUDENT_TEACHER"))
                .andExpect(jsonPath("$.content[0].retention_class").value("ACADEMIC"))
                .andExpect(jsonPath("$.content[0].state").value("PENDIENTE_DE_DECISION"))
                .andExpect(jsonPath("$.content[0].message_count").value(42))
                .andExpect(jsonPath("$.content[0].waiting_time").value("4 días"))
                .andExpect(jsonPath("$.content[0].waiting_time_days").value(4))
                .andExpect(jsonPath("$.content[0].content").doesNotExist())
                .andExpect(jsonPath("$.content[0].messages").doesNotExist());
    }

    @Test
    @DisplayName("3. Multiple batches with pagination: respects page size and parameters")
    void getBatchesPaginationSuccess() throws Exception {
        when(retentionBatchService.getBatches(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(1, 10), 50));

        mockMvc.perform(get("/api/chat/retention/batches")
                        .param("page", "1")
                        .param("size", "10")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(50));
    }

    @Test
    @DisplayName("4. Filter by course: passes course_id filter to service")
    void getBatchesFilterByCourseSuccess() throws Exception {
        when(retentionBatchService.getBatches(any(), eq(courseId), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/batches")
                        .param("course_id", courseId.toString())
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("5. PROFESSOR role receives 403 Forbidden")
    void getBatchesProfessorForbidden() throws Exception {
        mockMvc.perform(get("/api/chat/retention/batches")
                        .header(IdentityHeaders.USER_ID, profUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("6. STUDENT role receives 403 Forbidden")
    void getBatchesStudentForbidden() throws Exception {
        mockMvc.perform(get("/api/chat/retention/batches")
                        .header(IdentityHeaders.USER_ID, studentUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_STUDENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("7. Missing or unauthenticated user roles receives 403 Forbidden")
    void getBatchesAnonymousForbidden() throws Exception {
        mockMvc.perform(get("/api/chat/retention/batches"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("8. Alternative path mapping: /api/notifications/chat/retention/batches also responds")
    void getBatchesAlternativePathMappingSuccess() throws Exception {
        when(retentionBatchService.getBatches(any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/notifications/chat/retention/batches")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("9. Extend batch: valid request returns 200 OK and transitions to VIGENTE with audit (CA2)")
    void extendBatchValidReturns200Ok() throws Exception {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 365);
        final String reason = "Extensión administrativa por acreditación CONEAU";
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, reason);

        final RetentionBatchResponse response = new RetentionBatchResponse(
                batchId,
                courseId,
                "STUDENT_TEACHER",
                RetentionClass.ACADEMIC,
                futureDate,
                RetentionStatus.VIGENTE,
                null,
                150L,
                "0 días",
                0L,
                adminUserId,
                Instant.now(),
                RetentionDecisionAction.EXTENDED,
                reason,
                futureDate
        );

        when(retentionBatchService.extendBatch(eq(batchId), eq(adminUserId), any(ExtendRetentionBatchRequest.class)))
                .thenReturn(response);

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batch_id").value(batchId.toString()))
                .andExpect(jsonPath("$.state").value("VIGENTE"))
                .andExpect(jsonPath("$.decided_by").value(adminUserId.toString()))
                .andExpect(jsonPath("$.decision").value("EXTENDED"))
                .andExpect(jsonPath("$.reason").value(reason))
                .andExpect(jsonPath("$.message_count").value(150));
    }

    @Test
    @DisplayName("10. Extend batch: past expiration date returns 400 Bad Request")
    void extendBatchPastDateReturns400BadRequest() throws Exception {
        final Instant pastDate = Instant.now().minusSeconds(86400);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(pastDate, "Motivo válido");

        when(retentionBatchService.extendBatch(eq(batchId), eq(adminUserId), any(ExtendRetentionBatchRequest.class)))
                .thenThrow(new InvalidRetentionDateException("new_retention_until must be a future timestamp"));

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    @Test
    @DisplayName("11. Extend batch: missing or empty reason returns 422 Unprocessable Entity (BR-02)")
    void extendBatchEmptyReasonReturns422UnprocessableEntity() throws Exception {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 30);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, "");

        when(retentionBatchService.extendBatch(eq(batchId), eq(adminUserId), any(ExtendRetentionBatchRequest.class)))
                .thenThrow(new RetentionReasonRequiredException());

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE_CONTENT"));
    }

    @Test
    @DisplayName("12. Extend batch: already resolved batch returns 409 Conflict (BR-01)")
    void extendBatchAlreadyResolvedReturns409Conflict() throws Exception {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 30);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, "Intento de segundo dictamen");

        when(retentionBatchService.extendBatch(eq(batchId), eq(adminUserId), any(ExtendRetentionBatchRequest.class)))
                .thenThrow(new RetentionBatchAlreadyResolvedException(batchId, RetentionStatus.VIGENTE));

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));
    }

    @Test
    @DisplayName("13. Extend batch: idempotent retry of the same extension request returns 200 OK (BR-03)")
    void extendBatchIdempotentRetryReturns200Ok() throws Exception {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 180);
        final String reason = "Extensión ya aplicada";
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, reason);

        final RetentionBatchResponse existingResponse = new RetentionBatchResponse(
                batchId,
                courseId,
                "STUDENT_TEACHER",
                RetentionClass.ACADEMIC,
                futureDate,
                RetentionStatus.VIGENTE,
                null,
                55L,
                "0 días",
                0L,
                adminUserId,
                Instant.now(),
                RetentionDecisionAction.EXTENDED,
                reason,
                futureDate
        );

        when(retentionBatchService.extendBatch(eq(batchId), eq(adminUserId), any(ExtendRetentionBatchRequest.class)))
                .thenReturn(existingResponse);

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.batch_id").value(batchId.toString()))
                .andExpect(jsonPath("$.state").value("VIGENTE"));
    }

    @Test
    @DisplayName("14. Extend batch: non-admin (PROFESSOR / STUDENT) receives 403 Forbidden")
    void extendBatchNonAdminForbidden() throws Exception {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 30);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, "Intento docente");

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, profUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("15. Extend batch: unknown batchId returns 404 Not Found")
    void extendBatchNotFoundReturns404() throws Exception {
        final Instant futureDate = Instant.now().plusSeconds(86400 * 30);
        final ExtendRetentionBatchRequest request = new ExtendRetentionBatchRequest(futureDate, "Lote inexistente");

        when(retentionBatchService.extendBatch(eq(batchId), eq(adminUserId), any(ExtendRetentionBatchRequest.class)))
                .thenThrow(new RetentionBatchNotFoundException(batchId));

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/extend", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("16. Anonymize batch: valid request returns 202 Accepted with tracking response (HU 5/5 - T03)")
    void anonymizeBatchValidRequestReturns202() throws Exception {
        final UUID trackingId = UUID.randomUUID();
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "Conclusión de período lectivo");
        final AnonymizationTrackingResponse response = new AnonymizationTrackingResponse(
                trackingId,
                batchId,
                courseId,
                RetentionClass.ACADEMIC,
                RetentionStatus.ANONIMIZACION_EN_CURSO,
                adminUserId,
                Instant.now(),
                "Conclusión de período lectivo",
                "Anonymization job successfully queued for execution in HU 5/6"
        );

        when(retentionBatchService.requestAnonymization(
                eq(batchId), eq(adminUserId), any(AnonymizeRetentionBatchRequest.class)))
                .thenReturn(response);

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.tracking_id").value(trackingId.toString()))
                .andExpect(jsonPath("$.batch_id").value(batchId.toString()))
                .andExpect(jsonPath("$.state").value("ANONIMIZACION_EN_CURSO"))
                .andExpect(jsonPath("$.reason").value("Conclusión de período lectivo"));
    }

    @Test
    @DisplayName("17. Anonymize batch: missing confirmation returns 422 Unprocessable Entity (BR-01)")
    void anonymizeBatchMissingConfirmationReturns422() throws Exception {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(null, "Motivo válido");

        when(retentionBatchService.requestAnonymization(
                eq(batchId), eq(adminUserId), any(AnonymizeRetentionBatchRequest.class)))
                .thenThrow(new AnonymizationConfirmationRequiredException(batchId));

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE_CONTENT"));
    }

    @Test
    @DisplayName("18. Anonymize batch: mismatched confirmation returns 422 Unprocessable Entity (BR-01)")
    void anonymizeBatchMismatchedConfirmationReturns422() throws Exception {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(UUID.randomUUID().toString(), "Motivo válido");

        when(retentionBatchService.requestAnonymization(
                eq(batchId), eq(adminUserId), any(AnonymizeRetentionBatchRequest.class)))
                .thenThrow(new AnonymizationConfirmationRequiredException(batchId));

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE_CONTENT"));
    }

    @Test
    @DisplayName("19. Anonymize batch: empty reason returns 422 Unprocessable Entity")
    void anonymizeBatchEmptyReasonReturns422() throws Exception {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "   ");

        when(retentionBatchService.requestAnonymization(
                eq(batchId), eq(adminUserId), any(AnonymizeRetentionBatchRequest.class)))
                .thenThrow(new RetentionReasonRequiredException());

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error").value("UNPROCESSABLE_CONTENT"));
    }

    @Test
    @DisplayName("20. Anonymize batch: non-pending batch returns 409 Conflict (BR-03)")
    void anonymizeBatchNonPendingReturns409() throws Exception {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "Motivo válido");

        when(retentionBatchService.requestAnonymization(
                eq(batchId), eq(adminUserId), any(AnonymizeRetentionBatchRequest.class)))
                .thenThrow(new RetentionBatchAlreadyResolvedException(batchId, RetentionStatus.VIGENTE));

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));
    }

    @Test
    @DisplayName("21. Anonymize batch: idempotent retry returns 202 Accepted")
    void anonymizeBatchIdempotentRetryReturns202() throws Exception {
        final UUID trackingId = UUID.randomUUID();
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "Motivo válido");
        final AnonymizationTrackingResponse response = new AnonymizationTrackingResponse(
                trackingId,
                batchId,
                courseId,
                RetentionClass.ACADEMIC,
                RetentionStatus.ANONIMIZACION_EN_CURSO,
                adminUserId,
                Instant.now(),
                "Motivo válido",
                "Anonymization already in progress"
        );

        when(retentionBatchService.requestAnonymization(
                eq(batchId), eq(adminUserId), any(AnonymizeRetentionBatchRequest.class)))
                .thenReturn(response);

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.tracking_id").value(trackingId.toString()))
                .andExpect(jsonPath("$.state").value("ANONIMIZACION_EN_CURSO"));
    }

    @Test
    @DisplayName("22. Anonymize batch: non-admin (PROFESSOR / STUDENT) receives 403 Forbidden")
    void anonymizeBatchNonAdminForbidden() throws Exception {
        final AnonymizeRetentionBatchRequest request =
                new AnonymizeRetentionBatchRequest(batchId.toString(), "Intento docente");

        mockMvc.perform(post("/api/chat/retention/batches/{batchId}/anonymize", batchId)
                        .header(IdentityHeaders.USER_ID, profUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_PROFESSOR")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
    }
}
