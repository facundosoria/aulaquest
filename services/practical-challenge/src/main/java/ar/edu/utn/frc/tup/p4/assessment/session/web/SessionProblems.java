package ar.edu.utn.frc.tup.p4.assessment.session.web;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.DeadlineUploadRefusedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.PairingPepperNotConfiguredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionExpiredException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionNotActiveException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionRevokedException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SessionTokenInvalidException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionHeadUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SubmissionTooLargeException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.UnsupportedContractVersionException;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SignatureInvalidException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;
import java.util.Optional;

/**
 * The CON-600 answers of the failures of a session, in one place. The advice of the
 * controllers and the token filter both use it: an exception thrown inside a filter
 * never reaches an advice, so the filter answers with the same response itself.
 */
@SuppressWarnings("PMD.CommentSize")
final class SessionProblems {

    private SessionProblems() {
    }

    /**
     * Gives the response for a failure of a session.
     * @param failure the exception thrown while checking or using a session
     * @return the problem+json response, or empty when the exception is not one of the session
     */
    static Optional<ResponseEntity<ErrorApi>> of(RuntimeException failure) {
        if (failure instanceof SessionTokenInvalidException) {
            return Optional.of(problem(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_SESSION_TOKEN_INVALID, failure));
        }
        if (failure instanceof UnsupportedContractVersionException) {
            return Optional.of(problem(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_CONTRACT_VERSION_UNSUPPORTED, failure));
        }
        if (failure instanceof SessionRevokedException revoked) {
            return Optional.of(revoked(revoked));
        }
        if (failure instanceof SessionExpiredException) {
            return Optional.of(problem(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_SESSION_EXPIRED, failure));
        }
        if (failure instanceof SignatureInvalidException) {
            return Optional.of(problem(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_SIGNATURE_INVALID, failure));
        }
        if (failure instanceof AssessmentAccessDeniedException) {
            return Optional.of(problem(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, failure));
        }
        if (failure instanceof SessionNotActiveException) {
            return Optional.of(problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_SESSION_NOT_ACTIVE, failure));
        }
        if (failure instanceof AttemptNotActiveException) {
            return Optional.of(problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_ATTEMPT_NOT_ACTIVE, failure));
        }
        if (failure instanceof AssessmentUnavailableException || failure instanceof PairingPepperNotConfiguredException) {
            return Optional.of(problem(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.PRACTICAL_ASSESSMENT_NOT_CONFIGURED, failure));
        }
        if (failure instanceof AssessmentDisabledException) {
            return Optional.of(problem(HttpStatus.SERVICE_UNAVAILABLE, PracticalErrorCode.PRACTICAL_ASSESSMENT_DISABLED, failure));
        }
        if (failure instanceof SubmissionHeadUnavailableException) {
            return Optional.of(problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_SUBMISSION_HEAD_UNAVAILABLE, failure));
        }
        if (failure instanceof SubmissionTooLargeException) {
            return Optional.of(problem(HttpStatus.PAYLOAD_TOO_LARGE, PracticalErrorCode.PRACTICAL_SUBMISSION_TOO_LARGE, failure));
        }
        if (failure instanceof DeadlineUploadRefusedException refused) {
            return Optional.of(deadlineUploadRefused(refused));
        }
        return Optional.empty();
    }

    private static ResponseEntity<ErrorApi> deadlineUploadRefused(DeadlineUploadRefusedException failure) {
        if (failure.reason() == DeadlineUploadRefusedException.Reason.SESSION_NOT_CURRENT) {
            return ProblemResponses.coded(HttpStatus.FORBIDDEN, PracticalErrorCode.FORBIDDEN, failure.getMessage());
        }
        // A provider read that failed reserved nothing: the desktop retries with the same sealed commit.
        HttpStatus status = failure.reason() == DeadlineUploadRefusedException.Reason.HEAD_UNAVAILABLE
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.CONFLICT;
        return ProblemResponses.coded(status, PracticalErrorCode.PRACTICAL_DEADLINE_UPLOAD_REFUSED,
                "deadline-upload-refused", failure.getMessage(), Map.of("reason", failure.reason().name()));
    }

    private static ResponseEntity<ErrorApi> revoked(SessionRevokedException failure) {
        Map<String, Object> params = failure.getReason() == null
                ? Map.of() : Map.of("reason", failure.getReason().name());
        ResponseEntity<ErrorApi> response = ProblemResponses.coded(HttpStatus.UNAUTHORIZED,
                PracticalErrorCode.PRACTICAL_SESSION_REVOKED, "session-revoked", failure.getMessage(), params);
        if (failure.getReason() != null && response.getBody() != null) {
            response.getBody().setRevocationReason(failure.getReason().name());
        }
        return response;
    }

    private static ResponseEntity<ErrorApi> problem(HttpStatus status, PracticalErrorCode code,
            RuntimeException failure) {
        return ProblemResponses.coded(status, code, failure.getMessage());
    }
}
