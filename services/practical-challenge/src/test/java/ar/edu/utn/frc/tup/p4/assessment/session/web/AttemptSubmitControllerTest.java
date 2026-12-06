package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentSubmitResult;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AssessmentSubmitService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SubmitSignatureVerifier;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AttemptSubmitController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class AttemptSubmitControllerTest {

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";

    private static final String URL = "/api/practical-challenge/assessment/attempts/" + ATTEMPT_ID + "/submit";

    private static final String ERROR = "https://tpi.utn.frc/errors/";

    private static final String HEAD = "0123456789abcdef0123456789abcdef01234567";

    private static final SessionPrincipal PRINCIPAL = new SessionPrincipal(UUID.randomUUID(), ATTEMPT_ID, "student-1",
            "key", "spki", Set.of(SessionScope.SUBMIT));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AssessmentSubmitService service;

    @MockitoBean
    private ContractVersionPolicy contractVersions;

    @MockitoBean
    private SubmitSignatureVerifier signatures;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private ResultActions submit() throws Exception {
        return mockMvc.perform(post(URL).header("X-Assessment-Contract", "1.0")
                .header("X-Principal-Type", "assessment")
                .header("X-User-Id", "student-1")
                .header("X-Attempt-Id", ATTEMPT_ID)
                .header("X-Assessment-Scopes", "assessment.submit")
                .requestAttr(SessionPrincipal.ATTRIBUTE, PRINCIPAL));
    }

    @Test
    void answersTheFreezeInSnakeCaseWithoutABody() throws Exception {
        when(service.submit(any(SessionPrincipal.class), eq(ATTEMPT_ID))).thenReturn(new AssessmentSubmitResult(ATTEMPT_ID, HEAD, "MANUAL",
                Instant.parse("2026-10-09T12:00:00Z"), false, "PARTIAL_PENDING"));

        submit().andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID))
                .andExpect(jsonPath("$.submitted_sha").value(HEAD))
                .andExpect(jsonPath("$.mode").value("MANUAL"))
                .andExpect(jsonPath("$.frozen_at").value("2026-10-09T12:00:00Z"))
                .andExpect(jsonPath("$.already_frozen").value(false))
                .andExpect(jsonPath("$.dispatch_status").value("PARTIAL_PENDING"));
        verify(contractVersions).require("1.0");
    }

    @Test
    void passesTheSignedSessionOfTheBodyToTheVerifierBeforeSubmitting() throws Exception {
        when(service.submit(any(SessionPrincipal.class), eq(ATTEMPT_ID))).thenReturn(new AssessmentSubmitResult(ATTEMPT_ID, HEAD, "MANUAL",
                Instant.parse("2026-10-09T12:00:00Z"), false, "PARTIAL_PENDING"));
        String sessionId = PRINCIPAL.sessionId().toString();

        mockMvc.perform(post(URL).header("X-Assessment-Contract", "1.0")
                        .header("X-Principal-Type", "assessment")
                        .header("X-User-Id", "student-1")
                        .header("X-Attempt-Id", ATTEMPT_ID)
                        .header("X-Assessment-Scopes", "assessment.submit")
                        .requestAttr(SessionPrincipal.ATTRIBUTE, PRINCIPAL)
                        .contentType("application/json")
                        .content("{\"session_id\":\"" + sessionId
                                + "\",\"signed_at\":\"2026-10-09T12:00:00Z\",\"signature\":\"c2ln\"}"))
                .andExpect(status().isOk());

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(signatures, service);
        order.verify(signatures).verify(PRINCIPAL, sessionId, "2026-10-09T12:00:00Z", "c2ln");
        order.verify(service).submit(any(SessionPrincipal.class), eq(ATTEMPT_ID));
    }

    @Test
    void aSubmitTheVerifierRefusesFreezesNothing() throws Exception {
        doThrow(new SessionRevokedException(SessionEndReason.SUPERSEDED)).when(signatures)
                .verify(any(), any(), any(), any());

        submit().andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"));
        org.mockito.Mockito.verifyNoInteractions(service);
    }

    @Test
    void aMissingBodyReachesTheVerifierWithNothingSigned() throws Exception {
        submit();

        verify(signatures).verify(PRINCIPAL, null, null, null);
    }

    @Test
    void anUnsupportedContractVersionIsABadRequest() throws Exception {
        doThrow(new UnsupportedContractVersionException()).when(contractVersions).require(any());

        submit().andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR + "unsupported-contract-version"));
    }

    @Test
    void aDisabledEnvironmentIsARetryableServiceUnavailable() throws Exception {
        when(service.submit(any(SessionPrincipal.class), eq(ATTEMPT_ID))).thenThrow(new AssessmentDisabledException());

        submit().andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR + "assessment-disabled"));
    }

    @Test
    void aBranchWithoutCommitsIsAConflict() throws Exception {
        when(service.submit(any(SessionPrincipal.class), eq(ATTEMPT_ID))).thenThrow(new SubmissionHeadUnavailableException());

        submit().andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "submission-head-unavailable"));
    }

    @Test
    void aDeliveryBeyondTheBoundsIsPayloadTooLarge() throws Exception {
        when(service.submit(any(SessionPrincipal.class), eq(ATTEMPT_ID))).thenThrow(new SubmissionTooLargeException());

        submit().andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.type").value(ERROR + "submission-too-large"));
    }

    @Test
    void aTransientProviderFaultKeepsTheExistingServiceUnavailableMapping() throws Exception {
        when(service.submit(any(SessionPrincipal.class), eq(ATTEMPT_ID))).thenThrow(new ProviderTransientException("GitHub down"));

        submit().andExpect(status().isServiceUnavailable());
    }
}
