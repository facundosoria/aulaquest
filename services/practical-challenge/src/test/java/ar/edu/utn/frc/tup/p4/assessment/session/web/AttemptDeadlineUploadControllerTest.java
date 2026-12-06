package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.ContractVersionPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadClaimService.DeadlineUploadClaim;
import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineUploadService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException.Reason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The HTTP contract of the deadline upload claim (SES-019) on a web slice: the wire of the request and the
 * answer, the order of the checks the controller runs and the mapping of every refusal. The signature and the
 * reservation themselves are proved against the real components in {@link DeadlineUploadEndpointIntegrationTest}.
 */
@WebMvcTest(controllers = AttemptDeadlineUploadController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({SessionExceptionHandler.class, SecurityConfig.class, GatewayIdentityFilter.class})
class AttemptDeadlineUploadControllerTest {

    private static final String ATTEMPT_ID = "8be1f600-32c8-4526-8a9f-8f16982bc33c";

    private static final String URL = "/api/practical-challenge/assessment/attempts/" + ATTEMPT_ID
            + "/deadline-upload";

    private static final String ERROR = "https://tpi.utn.frc/errors/";

    private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

    private static final String SIGNED_AT = "2026-11-20T12:00:05Z";

    private static final SessionPrincipal PRINCIPAL = new SessionPrincipal(
            UUID.fromString("5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d"), ATTEMPT_ID, "student-1",
            "key", "spki", Set.of(SessionScope.SUBMIT));

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private DeadlineUploadService service;

    @MockitoBean
    private ContractVersionPolicy contractVersions;

    @TestConfiguration
    @EnableWebSecurity
    static class WebSecuritySliceConfig {
    }

    private ResultActions claim(String body) throws Exception {
        MockHttpServletRequestBuilder request = post(URL).header("X-Assessment-Contract", "1.0")
                .header("X-Principal-Type", "assessment")
                .header("X-User-Id", "student-1")
                .header("X-Attempt-Id", ATTEMPT_ID)
                .header("X-Assessment-Scopes", "assessment.submit")
                .requestAttr(SessionPrincipal.ATTRIBUTE, PRINCIPAL);
        if (body != null) {
            request.contentType("application/json").content(body);
        }
        return mockMvc.perform(request);
    }

    private static String signedBody() {
        return "{\"session_id\":\"" + PRINCIPAL.sessionId() + "\",\"commit_sha\":\"" + SHA
                + "\",\"signed_at\":\"" + SIGNED_AT + "\",\"signature\":\"c2ln\"}";
    }

    @Test
    void answersTheReservationInSnakeCase() throws Exception {
        UUID uploadId = UUID.randomUUID();
        Instant uploadUntil = Instant.parse("2026-11-20T12:03:00Z");
        when(service.claim(PRINCIPAL, ATTEMPT_ID, PRINCIPAL.sessionId().toString(), SHA, SIGNED_AT, "c2ln"))
                .thenReturn(new DeadlineUploadClaim(uploadId, SHA, uploadUntil));

        String json = claim(signedBody()).andExpect(status().isOk())
                .andExpect(jsonPath("$.upload_id").value(uploadId.toString()))
                .andExpect(jsonPath("$.upload_until").value("2026-11-20T12:03:00Z"))
                .andReturn().getResponse().getContentAsString();

        verify(contractVersions).require("1.0");
        assertThat(json).doesNotContain("uploadId", "uploadUntil");
    }

    @Test
    void passesTheSignedCommitOfTheBodyToTheUseCase() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any()))
                .thenReturn(new DeadlineUploadClaim(UUID.randomUUID(), SHA, Instant.parse("2026-11-20T12:03:00Z")));

        claim(signedBody()).andExpect(status().isOk());

        verify(service).claim(PRINCIPAL, ATTEMPT_ID, PRINCIPAL.sessionId().toString(), SHA, SIGNED_AT, "c2ln");
    }

    @Test
    void aMissingBodyReachesTheUseCaseWithNothingSigned() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any()))
                .thenReturn(new DeadlineUploadClaim(UUID.randomUUID(), SHA, Instant.parse("2026-11-20T12:03:00Z")));

        claim(null).andExpect(status().isOk());

        verify(service).claim(PRINCIPAL, ATTEMPT_ID, null, null, null, null);
    }

    @Test
    void aRefusedClaimIsAConflictWithItsReason() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any()))
                .thenThrow(new DeadlineUploadRefusedException(Reason.ALREADY_CLAIMED));

        claim(signedBody()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.code").value("PRACTICAL_DEADLINE_UPLOAD_REFUSED"))
                .andExpect(jsonPath("$.params.reason").value("ALREADY_CLAIMED"));
    }

    @Test
    void aClaimOutsideTheWindowIsAConflictToo() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any()))
                .thenThrow(new DeadlineUploadRefusedException(Reason.OUTSIDE_WINDOW));

        claim(signedBody()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.params.reason").value("OUTSIDE_WINDOW"));
    }

    @Test
    void anUnreadableProviderIsARetryableServiceUnavailable() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any()))
                .thenThrow(new DeadlineUploadRefusedException(Reason.HEAD_UNAVAILABLE));

        claim(signedBody()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR + "deadline-upload-refused"))
                .andExpect(jsonPath("$.params.reason").value("HEAD_UNAVAILABLE"));
    }

    @Test
    void aReplacedSessionIsUnauthorizedWithItsReason() throws Exception {
        doThrow(new SessionRevokedException(SessionEndReason.SUPERSEDED)).when(service)
                .claim(any(), any(), any(), any(), any(), any());

        claim(signedBody()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "session-revoked"))
                .andExpect(jsonPath("$.revocation_reason").value("SUPERSEDED"));
    }

    @Test
    void aSignatureMadeWithAnotherKeyIsUnauthorized() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any())).thenThrow(new SignatureInvalidException());

        claim(signedBody()).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value(ERROR + "signature-invalid"));
    }

    @Test
    void aMissingCommitShaIsAValidationErrorOfItsField() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any())).thenThrow(
                new InvalidExchangeRequestException("commitSha is required", "commit_sha",
                        PracticalErrorCode.VALIDATION_REQUIRED));

        claim("{\"session_id\":\"" + PRINCIPAL.sessionId() + "\",\"signed_at\":\"" + SIGNED_AT
                + "\",\"signature\":\"c2ln\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR + "validation-error"))
                .andExpect(jsonPath("$.errors[0].field").value("commit_sha"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_REQUIRED"));
    }

    @Test
    void anUnsupportedContractVersionIsABadRequest() throws Exception {
        doThrow(new UnsupportedContractVersionException()).when(contractVersions).require(any());

        claim(signedBody()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(ERROR + "unsupported-contract-version"));
        verifyNoInteractions(service);
    }

    @Test
    void aDisabledEnvironmentIsARetryableServiceUnavailable() throws Exception {
        when(service.claim(any(), any(), any(), any(), any(), any())).thenThrow(new AssessmentDisabledException());

        claim(signedBody()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value(ERROR + "assessment-disabled"));
    }
}
