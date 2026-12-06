package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import org.springframework.http.HttpHeaders;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import jakarta.servlet.http.HttpServletRequest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Maps ingestion verdicts to the documented Problem Details response types. */
@RestControllerAdvice(assignableTypes = AssessmentBatchController.class)
@Order(GlobalExceptionHandler.SCOPED_ADVICE_ORDER)
@SuppressWarnings("PMD.CommentSize")
public class AssessmentIngestionExceptionHandler {

    /** Logger of the best-effort body rejection evidence failures. */
    private static final Logger LOG = LoggerFactory.getLogger(AssessmentIngestionExceptionHandler.class);

    /**
     * Best-effort BATCH_REJECTED evidence for the failures raised before the service. Empty in
     * MVC slices that do not load the persistence adapter; present in the application context.
     */
    private final Optional<AssessmentRejectionEvidencePort> rejectionEvidence;

    /**
     * Creates the ingestion exception handler.
     *
     * @param rejectionEvidencePort best-effort rejection evidence boundary, absent in MVC slices
     */
    public AssessmentIngestionExceptionHandler(Optional<AssessmentRejectionEvidencePort> rejectionEvidencePort) {
        this.rejectionEvidence = rejectionEvidencePort;
    }

    /**
     * Translates a typed batch rejection.
     *
     * @param exception typed ingestion failure
     * @return Problem Details response
     */
    @ExceptionHandler(AssessmentIngestionException.class)
    public ResponseEntity<ErrorApi> handle(AssessmentIngestionException exception) {
        return switch (exception.category()) {
            case SIGNATURE_INVALID -> problem(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_SIGNATURE_INVALID);
            case SESSION_MISMATCH -> problem(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_SESSION_REVOKED);
            case DEVICE_KEY_MISMATCH -> problem(HttpStatus.UNAUTHORIZED, PracticalErrorCode.PRACTICAL_SIGNATURE_INVALID);
            case CHAIN_BREAK -> chainBreak(exception);
            case IDEMPOTENCY_CONFLICT -> problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_IDEMPOTENCY_CONFLICT);
            case EVENT_ID_CONFLICT -> problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_EVENT_ID_CONFLICT);
            case REPLAY -> chainBreak(exception);
            case BATCH_TOO_LARGE -> problem(HttpStatus.PAYLOAD_TOO_LARGE, PracticalErrorCode.PRACTICAL_BATCH_TOO_LARGE);
            case BATCH_HASH_INVALID, MALFORMED -> problem(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_BATCH_MALFORMED);
            case SESSION_NOT_ACTIVE -> problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_SESSION_NOT_ACTIVE);
            case WORKSPACE_NOT_READY -> problem(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_READY);
        };
    }

    /**
     * Maps a session that sent too many batches to 429 with the Retry-After header (ING-008).
     *
     * @param exception the rate limit error
     * @return the rate-limited Problem Details response with the retry hint
     */
    @ExceptionHandler(SourceRateLimitedException.class)
    public ResponseEntity<ErrorApi> handleRateLimited(SourceRateLimitedException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.getRetryAfterSeconds()))
                .body(ProblemResponses.body(HttpStatus.TOO_MANY_REQUESTS, PracticalErrorCode.RATE_LIMITED,
                        "rate-limited", HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(), exception.getMessage(),
                        Map.of("retryAfterSeconds", exception.getRetryAfterSeconds()), List.of()));
    }

    /**
     * Maps invalid JSON and bounded-stream failures to contract problems and records bounded
     * rejection evidence when the session was already authenticated (ING-013).
     *
     * @param exception Spring MVC body-conversion failure
     * @param request the request, for the authenticated session principal
     * @return malformed or batch-too-large Problem Details response
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorApi> handleBodyFailure(HttpMessageNotReadableException exception,
            HttpServletRequest request) {
        Throwable cause = exception;
        while (cause.getCause() != null && !cause.getCause().equals(cause)) {
            cause = cause.getCause();
        }
        if (cause instanceof AssessmentRequestBodyTooLargeException) {
            recordBodyRejection(request, AssessmentIngestionFailure.BATCH_TOO_LARGE);
            return problem(HttpStatus.PAYLOAD_TOO_LARGE, PracticalErrorCode.PRACTICAL_BATCH_TOO_LARGE);
        }
        recordBodyRejection(request, AssessmentIngestionFailure.MALFORMED);
        return problem(HttpStatus.BAD_REQUEST, PracticalErrorCode.PRACTICAL_BATCH_MALFORMED);
    }

    private void recordBodyRejection(HttpServletRequest request, AssessmentIngestionFailure failure) {
        Object attribute = request.getAttribute(SessionPrincipal.ATTRIBUTE);
        if (!(attribute instanceof SessionPrincipal principal) || rejectionEvidence.isEmpty()) {
            return;
        }
        try {
            // The body never parsed: only the reason code is safe metadata (ING-013).
            rejectionEvidence.get().record(new AuthenticatedAssessmentSession(principal.sessionId(),
                    principal.deviceKeyId(), principal.devicePublicKey()), null, failure);
        } catch (RuntimeException evidenceFailure) {
            LOG.warn("BATCH_REJECTED evidence could not be recorded for session {}: {}",
                    principal.sessionId(), evidenceFailure.getMessage());
        }
    }

    private ResponseEntity<ErrorApi> chainBreak(AssessmentIngestionException exception) {
        String message = "Assessment batch was rejected because its chain position is out of sync.";
        Long lastAcceptedSeq = exception.lastAcceptedSeq();
        if (lastAcceptedSeq == null || exception.lastAcceptedHash() == null || exception.lastReceiptHash() == null) {
            return ProblemResponses.coded(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_BATCH_CHAIN_BREAK,
                    message);
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("lastAcceptedSeq", lastAcceptedSeq);
        params.put("lastAcceptedHash", exception.lastAcceptedHash());
        params.put("lastReceiptHash", exception.lastReceiptHash());
        ErrorApi problem = ProblemResponses.body(HttpStatus.CONFLICT, PracticalErrorCode.PRACTICAL_BATCH_CHAIN_BREAK,
                PracticalErrorCode.PRACTICAL_BATCH_CHAIN_BREAK.legacySlug(), HttpStatus.CONFLICT.getReasonPhrase(),
                message, params, List.of());
        problem.setLastAcceptedSeq(lastAcceptedSeq);
        problem.setLastAcceptedHash(exception.lastAcceptedHash());
        problem.setLastReceiptHash(exception.lastReceiptHash());
        return ResponseEntity.status(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private ResponseEntity<ErrorApi> problem(HttpStatus status, PracticalErrorCode code) {
        return ProblemResponses.coded(status, code, "Assessment batch was rejected.");
    }
}
