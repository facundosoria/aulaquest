package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client;

import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalArchiveException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalProblemResponse;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Maps Tema 04 Gateway failures to domain exceptions. */
final class TheoreticalGatewayFailures {
    /** Reports content-not-ready openings. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TheoreticalGatewayFailures.class);

    private TheoreticalGatewayFailures() {
    }

    /** Builds the unavailable failure.
     * @param detail failure detail
     * @param cause underlying cause, may be null
     * @return the exception to raise
     */
    static TheoreticalAttemptProvisioningException unavailable(String detail, Throwable cause) {
        return new TheoreticalAttemptProvisioningException("THEORETICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, detail, cause);
    }

    /** Builds the invalid-response failure.
     * @param detail failure detail
     * @return the exception to raise
     */
    static TheoreticalAttemptProvisioningException invalid(String detail) {
        return new TheoreticalAttemptProvisioningException("THEORETICAL_ATTEMPT_INVALID_RESPONSE",
                HttpStatus.BAD_GATEWAY, detail);
    }

    /** Builds the archive-unavailable failure.
     * @param detail failure detail
     * @param cause underlying cause, may be null
     * @return the exception to raise
     */
    static TheoreticalArchiveException archiveUnavailable(String detail, Throwable cause) {
        return new TheoreticalArchiveException("THEORETICAL_ARCHIVE_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, detail, List.of(), cause);
    }

    /** Reads the problem code of an error answer.
     * @param exception error answer
     * @return the code, or null when unreadable
     */
    static String problemCode(RestClientResponseException exception) {
        try {
            TheoreticalProblemResponse problem = exception.getResponseBodyAs(TheoreticalProblemResponse.class);
            return problem == null ? null : problem.code();
        } catch (RestClientException | IllegalStateException unreadable) {
            return null;
        }
    }

    /** Classifies an opening answer Tema 04 refused.
     * @param request original identity of the opening
     * @param failure opening answer Tema 04 refused
     * @return the failure to raise, or null when the status check
     *     must confirm the opening
     */
    static TheoreticalAttemptProvisioningException openingRefusal(TheoreticalAttemptCreationRequest request,
            RestClientResponseException failure) {
        HttpStatusCode status = failure.getStatusCode();
        if (status == HttpStatus.NOT_FOUND) {
            // Tema 04 answers 404 when the challenge has no theoretical content.
            LOGGER.warn("THEORETICAL_CONTENT_NOT_READY phase=provisioning challengeId={} attemptId={}",
                    request.theoreticalChallengeId(), request.attemptId());
            return new TheoreticalAttemptProvisioningException("THEORETICAL_CONTENT_NOT_READY", HttpStatus.CONFLICT,
                    "Tema 04 has no content for this challenge", failure);
        }
        if (status == HttpStatus.FORBIDDEN
                && TheoreticalAttemptProvisioningException.NOT_AVAILABLE_FOR_STUDENT.equals(problemCode(failure))) {
            // The student is outside the audience of the challenge.
            return TheoreticalAttemptProvisioningException.audienceRefusal(failure);
        }
        if (status == HttpStatus.CONFLICT || status.is5xxServerError()) {
            return null;
        }
        if (status == HttpStatus.UNAUTHORIZED || status == HttpStatus.FORBIDDEN
                || status == HttpStatus.REQUEST_TIMEOUT || status == HttpStatus.TOO_MANY_REQUESTS) {
            // Credentials, a timeout or a rate limit: the same identity can
            // still open, as Tema 05 openings treat these statuses.
            return unavailable("Tema 04 attempt opening is unavailable (HTTP " + status.value() + ")", failure);
        }
        return new TheoreticalAttemptProvisioningException(TheoreticalAttemptProvisioningException.REJECTED,
                HttpStatus.BAD_GATEWAY, "Tema 04 rejected attempt opening", failure);
    }
}
