package com.utn.socialnotifications.chat.retention.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.socialnotifications.chat.security.ReviewerSecurityResolver;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.retention.dto.RetentionDecisionResponse;
import com.utn.socialnotifications.chat.retention.model.RetentionDecisionAction;
import com.utn.socialnotifications.chat.retention.model.RetentionStatus;
import com.utn.socialnotifications.chat.retention.service.RetentionDecisionService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Controller-level tests for retention decision history endpoint (HU 5/5 - T04, BR-01, BR-02).
 */
@DisplayName("HU 5/5 / T04 — Retention Decision History Controller suite")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods", "PMD.AvoidDuplicateLiterals"})
class RetentionDecisionControllerTest {

    private RetentionDecisionService decisionService;
    private ReviewerSecurityResolver securityResolver;
    private OrganizationResourceGuard organizationGuard;
    private MockMvc mockMvc;

    private UUID adminUserId;
    private UUID profUserId;
    private UUID courseId;
    private UUID channelId;
    private UUID batchId;
    private UUID decisionId;

    @BeforeEach
    void setUp() {
        decisionService = mock(RetentionDecisionService.class);
        securityResolver = new ReviewerSecurityResolver();
        organizationGuard = mock(OrganizationResourceGuard.class);
        when(organizationGuard.currentOrganizationId()).thenReturn(UUID.randomUUID());
        new ObjectMapper().registerModule(new JavaTimeModule());

        final RetentionDecisionController controller =
                new RetentionDecisionController(decisionService, securityResolver, organizationGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new ConversationExceptionHandler(), new RetentionExceptionHandler())
                .build();

        adminUserId = UUID.randomUUID();
        profUserId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        channelId = UUID.randomUUID();
        batchId = UUID.randomUUID();
        decisionId = UUID.randomUUID();
    }

    @Test
    @DisplayName("1. Empty list: returns 200 OK with empty content for ADMIN")
    void getDecisionsEmptyListSuccess() throws Exception {
        when(decisionService.getDecisions(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.content.length()").value(0))
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    @DisplayName("2. Single decision: returns all decision audit fields and no message content (BR-02)")
    void getDecisionsSingleSuccess() throws Exception {
        final Instant decidedAt = Instant.parse("2026-10-18T14:30:00Z");
        final Instant newUntil = Instant.parse("2027-10-18T14:30:00Z");
        final RetentionDecisionResponse response = new RetentionDecisionResponse(
                UUID.randomUUID(),
                decisionId,
                courseId,
                channelId,
                batchId,
                RetentionDecisionAction.EXTENDED,
                adminUserId,
                decidedAt,
                "Extensión académica de 1 año solicitada por decanato",
                RetentionStatus.PENDIENTE_DE_DECISION,
                RetentionStatus.VIGENTE,
                newUntil
        );

        when(decisionService.getDecisions(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].decision_id").value(decisionId.toString()))
                .andExpect(jsonPath("$.content[0].course_id").value(courseId.toString()))
                .andExpect(jsonPath("$.content[0].channel_id").value(channelId.toString()))
                .andExpect(jsonPath("$.content[0].batch_id").value(batchId.toString()))
                .andExpect(jsonPath("$.content[0].action").value("EXTENDED"))
                .andExpect(jsonPath("$.content[0].author").value(adminUserId.toString()))
                .andExpect(jsonPath("$.content[0].reason").value("Extensión académica de 1 año solicitada por decanato"))
                .andExpect(jsonPath("$.content[0].status_before").value("PENDIENTE_DE_DECISION"))
                .andExpect(jsonPath("$.content[0].status_after").value("VIGENTE"))
                .andExpect(jsonPath("$.content[0].new_retention_until").exists())
                .andExpect(jsonPath("$.content[0].content").doesNotExist())
                .andExpect(jsonPath("$.content[0].message").doesNotExist())
                .andExpect(jsonPath("$.content[0].messages").doesNotExist());
    }

    @Test
    @DisplayName("3. Filter by course: passes course_id to service")
    void getDecisionsFilterByCourseSuccess() throws Exception {
        when(decisionService.getDecisions(any(), eq(courseId), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .param("course_id", courseId.toString())
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("4. Filter by author: passes author and decided_by alias to service")
    void getDecisionsFilterByAuthorSuccess() throws Exception {
        when(decisionService.getDecisions(any(), any(), eq(adminUserId), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .param("author", adminUserId.toString())
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .param("decided_by", adminUserId.toString())
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("5. Filter by action: passes action to service")
    void getDecisionsFilterByActionSuccess() throws Exception {
        when(decisionService.getDecisions(any(), any(), any(), eq(RetentionDecisionAction.ANONYMIZATION_REQUESTED), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .param("action", "ANONYMIZATION_REQUESTED")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("6. Filter by date range: passes from and to to service")
    void getDecisionsFilterByDateRangeSuccess() throws Exception {
        final Instant from = Instant.parse("2026-10-01T00:00:00Z");
        final Instant to = Instant.parse("2026-10-19T23:59:59Z");

        when(decisionService.getDecisions(any(), any(), any(), any(), eq(from), eq(to), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .param("from", from.toString())
                        .param("to", to.toString())
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("7. Pagination: respects page and size parameters")
    void getDecisionsPaginationSuccess() throws Exception {
        when(decisionService.getDecisions(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(Collections.emptyList(), PageRequest.of(2, 15), 50));

        mockMvc.perform(get("/api/chat/retention/decisions")
                        .param("page", "2")
                        .param("size", "15")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(50));
    }

    @Test
    @DisplayName("8. Non-admin role (PROFESSOR) receives 403 Forbidden")
    void getDecisionsProfessorForbidden() throws Exception {
        mockMvc.perform(get("/api/chat/retention/decisions")
                        .header(IdentityHeaders.USER_ID, profUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_PROFESSOR"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("9. Modifying decisions via POST/PUT/DELETE is rejected (BR-01 read-only)")
    void modificationOfDecisionsIsRejected() throws Exception {
        mockMvc.perform(post("/api/chat/retention/decisions")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(put("/api/chat/retention/decisions")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isMethodNotAllowed());

        mockMvc.perform(delete("/api/chat/retention/decisions")
                        .header(IdentityHeaders.USER_ID, adminUserId.toString())
                        .header(IdentityHeaders.USER_ROLES, "ROLE_ADMIN"))
                .andExpect(status().isMethodNotAllowed());
    }
}
