package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionEndReason;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.ConsentRequiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.EnvironmentNotEligibleException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.InvalidExchangeRequestException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeIssueConflictException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingCodeRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotFoundException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Code, params and errors emitted by the session advice and its shared problem table. */
class SessionExceptionHandlerTest {

    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    private final SessionExceptionHandler handler = new SessionExceptionHandler();

    private static void assertProblem(ResponseEntity<ErrorApi> response, HttpStatus status, String code,
            String slug) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody().getCode()).isEqualTo(code);
        assertThat(response.getBody().getType()).isEqualTo(TYPE_PREFIX + slug);
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void codesTheSharedSessionProblems() {
        assertProblem(handler.attemptReadAccessDenied(new AssessmentAccessDeniedException()), HttpStatus.FORBIDDEN,
                "FORBIDDEN", "access-denied");
        assertProblem(handler.attemptNotActive(new AttemptNotActiveException()), HttpStatus.CONFLICT,
                "PRACTICAL_ATTEMPT_NOT_ACTIVE", "attempt-not-active");
        assertProblem(handler.sessionNotActive(new SessionNotActiveException()), HttpStatus.CONFLICT,
                "PRACTICAL_SESSION_NOT_ACTIVE", "session-not-active");
        assertProblem(handler.sessionTokenRefused(new SessionTokenInvalidException()), HttpStatus.UNAUTHORIZED,
                "PRACTICAL_SESSION_TOKEN_INVALID", "session-token-invalid");
        assertProblem(handler.sessionTokenRefused(new SessionExpiredException()), HttpStatus.UNAUTHORIZED,
                "PRACTICAL_SESSION_EXPIRED", "session-expired");
        assertProblem(handler.sessionTokenRefused(new SignatureInvalidException()), HttpStatus.UNAUTHORIZED,
                "PRACTICAL_SIGNATURE_INVALID", "signature-invalid");
        assertProblem(handler.assessmentDisabled(new AssessmentDisabledException()),
                HttpStatus.SERVICE_UNAVAILABLE, "PRACTICAL_ASSESSMENT_DISABLED", "assessment-disabled");
        assertProblem(handler.notConfigured(new AssessmentUnavailableException("rule")),
                HttpStatus.SERVICE_UNAVAILABLE, "PRACTICAL_ASSESSMENT_NOT_CONFIGURED", "assessment-not-configured");
        assertProblem(handler.submissionRefused(new SubmissionHeadUnavailableException()), HttpStatus.CONFLICT,
                "PRACTICAL_SUBMISSION_HEAD_UNAVAILABLE", "submission-head-unavailable");
        assertProblem(handler.submissionRefused(new SubmissionTooLargeException()), HttpStatus.PAYLOAD_TOO_LARGE,
                "PRACTICAL_SUBMISSION_TOO_LARGE", "submission-too-large");
    }

    @Test
    void codesTheProblemsOfTheAdviceItself() {
        assertProblem(handler.environmentNotEligible(new EnvironmentNotEligibleException()), HttpStatus.CONFLICT,
                "PRACTICAL_ENVIRONMENT_NOT_ELIGIBLE", "environment-not-eligible");
        assertProblem(handler.pairingCodeInvalid(new PairingCodeInvalidException()), HttpStatus.UNAUTHORIZED,
                "PRACTICAL_PAIRING_CODE_INVALID", "pairing-code-invalid");
        assertProblem(handler.sessionNotFound(new SessionNotFoundException()), HttpStatus.NOT_FOUND,
                "PRACTICAL_SESSION_NOT_FOUND", "session-not-found");
        assertProblem(handler.issueConflict(new PairingCodeIssueConflictException()), HttpStatus.CONFLICT,
                "PRACTICAL_PAIRING_CODE_CONFLICT", "pairing-code-conflict");
        assertProblem(handler.attemptNotFound(new AttemptNotFoundException("a")), HttpStatus.NOT_FOUND,
                "PRACTICAL_ATTEMPT_NOT_FOUND", "attempt-not-found");
        assertProblem(handler.unsupportedContractVersion(new UnsupportedContractVersionException()),
                HttpStatus.BAD_REQUEST, "PRACTICAL_CONTRACT_VERSION_UNSUPPORTED", "unsupported-contract-version");
        assertProblem(handler.malformedBody(null), HttpStatus.BAD_REQUEST, "BAD_REQUEST", "malformed-request-body");
    }

    @Test
    void addsTheRevocationReasonAsParamAndKeepsTheLegacyMember() {
        ErrorApi body = handler.sessionTokenRefused(new SessionRevokedException(SessionEndReason.ADMIN)).getBody();

        assertThat(body.getCode()).isEqualTo("PRACTICAL_SESSION_REVOKED");
        assertThat(body.getRevocationReason()).isEqualTo("ADMIN");
        assertThat(body.getParams()).containsEntry("reason", "ADMIN");
    }

    @Test
    void keepsNoReasonWhenTheRevocationHasNone() {
        ErrorApi body = handler.sessionTokenRefused(new SessionRevokedException()).getBody();

        assertThat(body.getRevocationReason()).isNull();
        assertThat(body.getParams()).isEmpty();
    }

    @Test
    void keepsTheRetryHeaderAndLegacyMemberOfARateLimit() {
        ResponseEntity<ErrorApi> byCode = handler.codeRateLimited(new PairingCodeRateLimitedException(30));
        ResponseEntity<ErrorApi> bySource = handler.sourceRateLimited(new SourceRateLimitedException(7));

        assertProblem(byCode, HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", "rate-limited");
        assertThat(byCode.getHeaders().getFirst("Retry-After")).isEqualTo("30");
        assertThat(byCode.getBody().getRetryAfterSeconds()).isEqualTo(30L);
        assertThat(byCode.getBody().getParams()).containsEntry("retryAfterSeconds", 30L);
        assertThat(bySource.getBody().getParams()).containsEntry("retryAfterSeconds", 7L);
    }

    @Test
    void listsTheInvalidFieldOfAnExchangeRequest() {
        ErrorApi body = handler.invalidExchangeRequest(new InvalidExchangeRequestException(
                "reason must have between 5 and 500 characters", "reason",
                PracticalErrorCode.VALIDATION_OUT_OF_RANGE, Map.of("min", 5, "max", 500))).getBody();

        assertThat(body.getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(body.getMessage()).isEqualTo("reason must have between 5 and 500 characters");
        assertThat(body.getErrors()).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo("reason");
            assertThat(error.getCode()).isEqualTo("VALIDATION_OUT_OF_RANGE");
            assertThat(error.getParams()).containsEntry("min", 5).containsEntry("max", 500);
        });
    }

    @Test
    void anExchangeRequestWithoutFieldKeepsAnEmptyErrorList() {
        ErrorApi body = handler.invalidExchangeRequest(new InvalidExchangeRequestException("devicePublicKey bad"))
                .getBody();

        assertThat(body.getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(body.getErrors()).isEmpty();
        assertThat(new InvalidExchangeRequestException("m", new RuntimeException()).getField()).isNull();
    }

    @Test
    void addsTheConsentReasonAsParam() {
        ErrorApi body = handler.consentRequired(new ConsentRequiredException(
                ConsentRequiredException.Reason.DATE_IN_FUTURE, "Fecha posterior")).getBody();
        ErrorApi unknown = handler.consentRequired(new ConsentRequiredException("Sin motivo")).getBody();

        assertThat(body.getCode()).isEqualTo("PRACTICAL_CONSENT_REQUIRED");
        assertThat(body.getType()).isEqualTo(TYPE_PREFIX + "consent-required");
        assertThat(body.getParams()).containsEntry("reason", "date_in_future");
        assertThat(body.getMessage()).isEqualTo("Fecha posterior");
        assertThat(unknown.getParams()).isEmpty();
    }
}
