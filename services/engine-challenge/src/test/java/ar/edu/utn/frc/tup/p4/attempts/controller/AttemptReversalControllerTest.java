package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptReversal;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptReversalRequest;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptReversalStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptAlreadyReversedException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotSettledException;
import ar.edu.utn.frc.tup.p4.shared.error.ReversalNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptReversalEntity;
import java.time.Instant;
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

/** Verifies reversal HTTP authorization, payload validation, wire naming and error mapping. */
@SpringBootTest
@AutoConfigureMockMvc
class AttemptReversalControllerTest {

    private static final UUID PROFESSOR_ID = UUID.randomUUID();
    private static final UUID ADMIN_ID = UUID.randomUUID();
    private static final UUID GESTOR_ID = UUID.randomUUID();
    private static final UUID STUDENT_ID = UUID.randomUUID();
    private static final UUID CHALLENGE_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final UUID REVERSAL_EVENT_ID = UUID.randomUUID();
    private static final UUID CLOSURE_EVENT_ID = UUID.randomUUID();
    private static final Instant REQUESTED_AT = Instant.parse("2026-10-19T12:00:00Z");
    private static final String REASON = "Duplicated evaluation after a regrade";

    @Autowired
    private MockMvc mockMvc;

    @Value("${app.api.private-path}")
    private String privatePath;

    @MockitoBean
    private AttemptReversal reversals;

    @Test
    @DisplayName("Professor requests a reversal and receives the snake_case contract")
    void professorCanRequestReversal() throws Exception {
        when(reversals.reverse(eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(REASON),
                eq(ClosurePerformer.staff(PROFESSOR_ID, false)), any()))
                .thenReturn(pendingReversal(AttemptReversalStatus.PENDING, PROFESSOR_ID,
                        ClosurePerformer.ROLE_PROFESSOR));

        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.reason").value(REASON))
                .andExpect(jsonPath("$.requested_by").value(PROFESSOR_ID.toString()))
                .andExpect(jsonPath("$.requested_by_role").value(ClosurePerformer.ROLE_PROFESSOR))
                .andExpect(jsonPath("$.requested_at").exists())
                .andExpect(jsonPath("$.attemptId").doesNotExist())
                .andExpect(jsonPath("$.requestedBy").doesNotExist())
                .andExpect(jsonPath("$.requestedByRole").doesNotExist());

        verify(reversals).reverse(CHALLENGE_ID, ATTEMPT_ID, REASON,
                ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    @DisplayName("Administrator reverses with the ADMIN role published as requested_by_role")
    void administratorCanRequestReversal() throws Exception {
        when(reversals.reverse(eq(CHALLENGE_ID), eq(ATTEMPT_ID), eq(REASON),
                eq(ClosurePerformer.staff(ADMIN_ID, true)), any()))
                .thenReturn(pendingReversal(AttemptReversalStatus.PENDING, ADMIN_ID,
                        ClosurePerformer.ROLE_ADMIN));

        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"" + REASON + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requested_by_role").value(ClosurePerformer.ROLE_ADMIN));
    }

    @Test
    @DisplayName("Student principal is forbidden from requesting a reversal")
    void studentIsForbidden() throws Exception {
        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Student asked for it\"}"))
                .andExpect(status().isForbidden());

        verify(reversals, never()).reverse(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Anonymous caller without identity headers receives 401 Unauthorized")
    void anonymousRequestIsUnauthorized() throws Exception {
        mockMvc.perform(post(reversalUrl())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"No auth token\"}"))
                .andExpect(status().isUnauthorized());

        verify(reversals, never()).reverse(any(), any(), any(), any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "\t\n"})
    @DisplayName("Rejects blank or whitespace reason with 400 Bad Request")
    void rejectsBlankReason(String blankReason) throws Exception {
        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"reason\":\"%s\"}", blankReason)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(reversals, never()).reverse(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Rejects a reason longer than Accounting's ledger limit with 400 Bad Request")
    void rejectsOversizedReason() throws Exception {
        String oversizedReason = "x".repeat(AttemptReversalRequest.REASON_MAX_LENGTH + 1);

        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"reason\":\"%s\"}", oversizedReason)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));

        verify(reversals, never()).reverse(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Maps AttemptNotFoundException to RFC 9457 404 Not Found problem detail")
    void mapsAttemptNotFoundTo404() throws Exception {
        when(reversals.reverse(any(), any(), any(), any(), any()))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Irrelevant\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"));
    }

    @Test
    @DisplayName("Maps AttemptNotSettledException to a 409 attempt-not-settled problem detail")
    void mapsNotSettledTo409() throws Exception {
        when(reversals.reverse(any(), any(), any(), any(), any()))
                .thenThrow(new AttemptNotSettledException(ATTEMPT_ID, "its status is STARTED"));

        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Irrelevant\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-settled"));
    }

    @Test
    @DisplayName("Maps AttemptAlreadyReversedException to a 409 attempt-already-reversed detail")
    void mapsAlreadyReversedTo409() throws Exception {
        when(reversals.reverse(any(), any(), any(), any(), any()))
                .thenThrow(new AttemptAlreadyReversedException(ATTEMPT_ID));

        mockMvc.perform(post(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Irrelevant\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-already-reversed"));
    }

    @Test
    @DisplayName("Professor can query latest reversal state via GET")
    void professorCanQueryLatestReversal() throws Exception {
        when(reversals.getLatestReversal(CHALLENGE_ID, ATTEMPT_ID, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(pendingReversal(AttemptReversalStatus.PENDING, PROFESSOR_ID,
                        ClosurePerformer.ROLE_PROFESSOR));

        mockMvc.perform(get(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.event_id").value(REVERSAL_EVENT_ID.toString()))
                .andExpect(jsonPath("$.closure_event_id").value(CLOSURE_EVENT_ID.toString()))
                .andExpect(jsonPath("$.reason").value(REASON))
                .andExpect(jsonPath("$.requested_by").value(PROFESSOR_ID.toString()))
                .andExpect(jsonPath("$.requested_by_role").value(ClosurePerformer.ROLE_PROFESSOR))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.eventId").doesNotExist())
                .andExpect(jsonPath("$.closureEventId").doesNotExist());
    }

    @Test
    @DisplayName("Gestor can query latest reversal state via GET (G09-HU40)")
    void gestorCanQueryLatestReversal() throws Exception {
        when(reversals.getLatestReversal(CHALLENGE_ID, ATTEMPT_ID, ClosurePerformer.staff(GESTOR_ID, false), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(pendingReversal(AttemptReversalStatus.APPLIED, ADMIN_ID,
                        ClosurePerformer.ROLE_ADMIN));

        mockMvc.perform(get(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, GESTOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "GESTOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPLIED"));
    }

    @Test
    @DisplayName("Administrator can query latest reversal state via GET")
    void administratorCanQueryLatestReversal() throws Exception {
        when(reversals.getLatestReversal(CHALLENGE_ID, ATTEMPT_ID, ClosurePerformer.staff(ADMIN_ID, true), TestOrganizations.TEST_ORGANIZATION))
                .thenReturn(pendingReversal(AttemptReversalStatus.REJECTED, ADMIN_ID,
                        ClosurePerformer.ROLE_ADMIN));

        mockMvc.perform(get(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, ADMIN_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    @DisplayName("Student is forbidden from querying reversal state directly")
    void studentIsForbiddenFromQueryingReversal() throws Exception {
        mockMvc.perform(get(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, STUDENT_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isForbidden());

        verify(reversals, never()).getLatestReversal(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Anonymous caller querying reversal state receives 401 Unauthorized")
    void anonymousQueryingReversalIsUnauthorized() throws Exception {
        mockMvc.perform(get(reversalUrl()))
                .andExpect(status().isUnauthorized());

        verify(reversals, never()).getLatestReversal(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Maps ReversalNotFoundException to RFC 9457 404 Not Found problem detail")
    void mapsReversalNotFoundTo404() throws Exception {
        when(reversals.getLatestReversal(CHALLENGE_ID, ATTEMPT_ID, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new ReversalNotFoundException(ATTEMPT_ID));

        mockMvc.perform(get(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/reversal-not-found"));
    }

    @Test
    @DisplayName("Maps AttemptNotFoundException to RFC 9457 404 on GET reversal")
    void mapsAttemptNotFoundTo404OnGet() throws Exception {
        when(reversals.getLatestReversal(CHALLENGE_ID, ATTEMPT_ID, ClosurePerformer.staff(PROFESSOR_ID, false), TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        mockMvc.perform(get(reversalUrl())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, PROFESSOR_ID.toString())
                        .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"));
    }

    private AttemptReversalEntity pendingReversal(
            AttemptReversalStatus status, UUID requestedBy, String requestedByRole) {
        AttemptReversalEntity reversal = new AttemptReversalEntity();
        reversal.setEventId(REVERSAL_EVENT_ID);
        reversal.setClosureEventId(CLOSURE_EVENT_ID);
        reversal.setAttemptId(ATTEMPT_ID);
        reversal.setReason(REASON);
        reversal.setRequestedBy(requestedBy);
        reversal.setRequestedByRole(requestedByRole);
        reversal.setRequestedAt(REQUESTED_AT);
        reversal.setStatus(status);
        return reversal;
    }

    private String reversalUrl() {
        return privatePath + "/challenges/" + CHALLENGE_ID + "/intentos/" + ATTEMPT_ID + "/reversion";
    }
}
