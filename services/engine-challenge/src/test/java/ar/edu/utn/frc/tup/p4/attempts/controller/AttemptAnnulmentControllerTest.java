package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyClosedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies attempt annulment HTTP authorization, payload validation, wire naming and error mapping. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class AttemptAnnulmentControllerTest {

    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final LocalDateTime COMPLETED_AT = LocalDateTime.of(2026, 10, 14, 2, 30, 15);

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptAnnulment annulment;

    @Test
    @DisplayName("Professor can annul open attempt and receives snake_case response payload")
    void professorCanAnnulAttempt() throws Exception {
        AttemptEntity annulled = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .status(AttemptStatus.FAILED)
                .closureReason("Annulled due to cheating suspicion")
                .completedAt(COMPLETED_AT)
                .build();

        when(annulment.annul(eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq("Annulled due to cheating suspicion"),
                eq(ClosurePerformer.staff(PROFESSOR_ID, false)), any()))
                .thenReturn(annulled);

        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Annulled due to cheating suspicion\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.closure_reason").value("Annulled due to cheating suspicion"))
                .andExpect(jsonPath("$.completed_at").value(COMPLETED_AT.toString()))
                .andExpect(jsonPath("$.attemptId").doesNotExist())
                .andExpect(jsonPath("$.closureReason").doesNotExist())
                .andExpect(jsonPath("$.completedAt").doesNotExist());

        verify(annulment).annul(CHALLENGE_ID, ATTEMPT_ID, "Annulled due to cheating suspicion",
                ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Administrator can annul attempt across courses with admin flag set")
    void adminCanAnnulAttempt() throws Exception {
        AttemptEntity annulled = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .status(AttemptStatus.FAILED)
                .closureReason("Administrative correction")
                .completedAt(COMPLETED_AT)
                .build();

        when(annulment.annul(eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq("Administrative correction"),
                eq(ClosurePerformer.staff(ADMIN_ID, true)), any()))
                .thenReturn(annulled);

        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Administrative correction\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.closure_reason").value("Administrative correction"));

        verify(annulment).annul(CHALLENGE_ID, ATTEMPT_ID, "Administrative correction",
                ClosurePerformer.staff(ADMIN_ID, true), TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Student principal is strictly forbidden from annulling an attempt")
    void studentIsForbiddenFromAnnulling() throws Exception {
        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Student requested cancellation\"}"))
                .andExpect(status().isForbidden());

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Service principal without staff roles is forbidden from annulling an attempt")
    void servicePrincipalIsForbiddenFromAnnulling() throws Exception {
        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "course-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Automated cleanup\"}"))
                .andExpect(status().isForbidden());

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Anonymous caller without identity headers receives 401 Unauthorized")
    void anonymousRequestIsUnauthorized() throws Exception {
        mockMvc.perform(post(annulUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"No auth token\"}"))
                .andExpect(status().isUnauthorized());

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n"})
    @DisplayName("Rejects blank or whitespace reason with 400 Bad Request")
    void rejectsBlankReason(String blankReason) throws Exception {
        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"reason\":\"%s\"}", blankReason)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejects missing reason property with 400 Bad Request")
    void rejectsMissingReasonProperty() throws Exception {
        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Maps AttemptNotFoundException to RFC 9457 404 Not Found problem detail")
    void mapsAttemptNotFoundTo404() throws Exception {
        when(annulment.annul(any(), any(), any(), any(), any()))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Irrelevant\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("Maps AttemptAlreadyClosedException to RFC 9457 409 Conflict problem detail")
    void mapsAttemptAlreadyClosedTo409() throws Exception {
        when(annulment.annul(any(), any(), any(), any(), any()))
                .thenThrow(new AttemptAlreadyClosedException(ATTEMPT_ID, AttemptStatus.COMPLETED));

        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Irrelevant\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("Rejects student principal with 403 Forbidden even with an empty payload body")
    void rejectsStudentWithEmptyPayloadAsForbidden() throws Exception {
        mockMvc.perform(post(annulUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isForbidden());

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    private String annulUrl() {
        return privatePath + "/challenges/" + CHALLENGE_ID + "/intentos/" + ATTEMPT_ID + "/anulacion";
    }
}
