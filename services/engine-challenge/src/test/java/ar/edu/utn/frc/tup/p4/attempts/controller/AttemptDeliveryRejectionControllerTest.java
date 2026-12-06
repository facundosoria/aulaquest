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
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptDeliveryRejection;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptOwnershipException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies attempt delivery HTTP authorization, request validation, wire naming and error mapping. */
@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("PMD.CommentSize")
class AttemptDeliveryRejectionControllerTest {

    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final LocalDateTime SUBMITTED_AT = LocalDateTime.of(2026, 10, 14, 3, 15, 30);
    private static final long RESOLUTION_SECONDS = 345L;

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptDeliveryRejection rejection;

    @Test
    @DisplayName("Authenticated student receives 200 OK with snake_case delivery response when accepted")
    void studentReceivesDeliveryResponseWhenAccepted() throws Exception {
        AttemptEntity delivered = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .challengeId(CHALLENGE_ID)
                .studentId(STUDENT_ID)
                .status(AttemptStatus.SUBMITTED)
                .submittedAt(SUBMITTED_AT)
                .resolutionDurationSeconds(RESOLUTION_SECONDS)
                .build();

        when(rejection.reject(eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(STUDENT_ID), any())).thenReturn(delivered);

        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"solution\":\"class Main{}\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.submitted_at").value(SUBMITTED_AT.toString()))
                .andExpect(jsonPath("$.resolution_duration_seconds").value(RESOLUTION_SECONDS))
                .andExpect(jsonPath("$.attemptId").doesNotExist())
                .andExpect(jsonPath("$.submittedAt").doesNotExist())
                .andExpect(jsonPath("$.resolutionDurationSeconds").doesNotExist());

        verify(rejection).reject(CHALLENGE_ID, ATTEMPT_ID, STUDENT_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Professor is strictly forbidden from delivering an attempt")
    void professorIsForbiddenFromDelivering() throws Exception {
        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isForbidden());

        verify(rejection, never()).reject(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Administrator is strictly forbidden from delivering an attempt")
    void adminIsForbiddenFromDelivering() throws Exception {
        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isForbidden());

        verify(rejection, never()).reject(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Service principal is forbidden from delivering an attempt")
    void servicePrincipalIsForbiddenFromDelivering() throws Exception {
        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "content-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isForbidden());

        verify(rejection, never()).reject(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Anonymous caller without identity headers receives 401 Unauthorized")
    void anonymousRequestIsUnauthorized() throws Exception {
        mockMvc.perform(post(deliveryUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isUnauthorized());

        verify(rejection, never()).reject(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejects missing resolution body with 400 Bad Request")
    void rejectsMissingResolutionPayload() throws Exception {
        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(rejection, never()).reject(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Maps AttemptOwnershipException to RFC 9457 403 Forbidden problem detail")
    void mapsAttemptOwnershipExceptionTo403() throws Exception {
        when(rejection.reject(any(), any(), any(), any())).thenThrow(new AttemptOwnershipException());

        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("Maps AttemptNotFoundException to RFC 9457 404 Not Found problem detail")
    void mapsAttemptNotFoundTo404() throws Exception {
        when(rejection.reject(any(), any(), any(), any())).thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @DisplayName("Maps PracticalDeliveryNotSupportedException to RFC 9457 409 Conflict problem detail")
    void mapsPracticalDeliveryNotSupportedTo409() throws Exception {
        when(rejection.reject(any(), any(), any(), any())).thenThrow(new PracticalDeliveryNotSupportedException());

        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("Maps TheoreticalDeliveryNotSupportedException to RFC 9457 409 Conflict problem detail")
    void mapsTheoreticalDeliveryNotSupportedTo409() throws Exception {
        when(rejection.reject(any(), any(), any(), any())).thenThrow(new TheoreticalDeliveryNotSupportedException());

        mockMvc.perform(post(deliveryUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolution\":{\"answer\":\"test\"}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    private String deliveryUrl() {
        return privatePath + "/challenges/" + CHALLENGE_ID + "/intentos/" + ATTEMPT_ID + "/entrega";
    }
}
