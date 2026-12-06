package ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client;

import static ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.TheoreticalGatewayCalls.required;
import static ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.TheoreticalGatewayFailures.archiveUnavailable;
import static ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.TheoreticalGatewayFailures.invalid;
import static ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.TheoreticalGatewayFailures.problemCode;
import static ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.TheoreticalGatewayFailures.unavailable;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalArchiveException;
import ar.edu.utn.frc.tup.p4.shared.error.TheoreticalContentCopyException;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.TheoreticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.TheoreticalGatewayCalls.Scope;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentCopyResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentExistsResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentDescriptorResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalDeactivationCheckResponse;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Authoritative Tema 04 reads and idempotent attempt opening through the Gateway. */
@Component
public final class GatewayTheoreticalChallengeClient {
    /** Reports ambiguous POST outcomes before the status GET. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayTheoreticalChallengeClient.class);
    /** Tema 04 code of a 404 for an attempt it does not hold. */
    public static final String ATTEMPT_NOT_FOUND_CODE = "THEORY_ATTEMPT_NOT_FOUND";

    /** Authenticated Gateway calls. */
    private final TheoreticalGatewayCalls calls;

    /** Creates the authenticated Tema 04 adapter.
     * @param gatewayClient configured Gateway client
     * @param tokenProvider service token provider
     * @param settings remote routes and audience
     */
    public GatewayTheoreticalChallengeClient(RestClient gatewayClient, GatewayServiceTokenProvider tokenProvider,
            TheoreticalChallengeGatewayProperties settings) {
        calls = new TheoreticalGatewayCalls(gatewayClient, tokenProvider, settings);
    }

    /** Reads whether a challenge has persisted content.
     * @param challengeId Motor challenge identity
     * @param organizationId persisted organization of the challenge
     * @return whether Tema 04 has content
     */
    public boolean contentExists(UUID challengeId, UUID organizationId) {
        String path = required(calls.routes().contentExistsPath());
        TheoreticalContentExistsResponse response;
        try {
            response = calls.get(new Scope(path, organizationId, challengeId),
                    TheoreticalContentExistsResponse.class);
        } catch (ServiceTokenUnavailableException | RestClientException failure) {
            throw unavailable("Tema 04 content confirmation is unavailable", failure);
        }
        if (!TheoreticalResponseChecks.validContentExists(response, challengeId)) {
            throw invalid("Tema 04 returned an invalid content confirmation");
        }
        return response.contentExists();
    }

    /** Checks whether Tema 04 permits archival.
     * Any failure, 404 included, fails closed.
     * @param challengeId Motor challenge identity
     * @param organizationId persisted organization of the challenge
     * @return refusal reasons, empty when archival is permitted
     */
    public List<String> checkDeactivation(UUID challengeId, UUID organizationId) {
        String path = calls.routes().deactivationCheckPath();
        if (!StringUtils.hasText(path)) {
            throw archiveUnavailable("Tema 04 deactivation check is not configured", null);
        }
        TheoreticalDeactivationCheckResponse response;
        try {
            response = calls.get(new Scope(path, organizationId, challengeId),
                    TheoreticalDeactivationCheckResponse.class);
        } catch (RestClientException failure) {
            throw archiveUnavailable("Tema 04 deactivation check is unavailable", failure);
        }
        if (response == null || response.allowed() == null) {
            throw archiveUnavailable("Tema 04 returned an invalid deactivation check", null);
        }
        List<String> reasons;
        try {
            reasons = response.safeReasons();
        } catch (RuntimeException invalid) {
            throw archiveUnavailable("Tema 04 returned invalid deactivation reasons", invalid);
        }
        if (!response.allowed()) {
            throw new TheoreticalArchiveException("THEORETICAL_ARCHIVE_NOT_ALLOWED", HttpStatus.CONFLICT,
                    "Tema 04 does not permit archival", reasons, null);
        }
        return List.of();
    }

    /** Describes current content and its revision, without correction keys.
     * Uses the regular service token, not the copy scope.
     * @param challengeId Motor challenge identity, also Tema 04's content source
     * @param organizationId persisted organization of the challenge
     * @return the description, or empty when Tema 04 has no content
     */
    public Optional<TheoreticalContentDescriptorResponse> describe(UUID challengeId, UUID organizationId) {
        String path = required(calls.routes().contentDescriptorPath());
        TheoreticalContentDescriptorResponse response;
        try {
            response = calls.get(new Scope(path, organizationId, challengeId),
                    TheoreticalContentDescriptorResponse.class);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        } catch (RestClientException failure) {
            throw unavailable("Tema 04 content descriptor is unavailable", failure);
        }
        if (!TheoreticalResponseChecks.validDescriptor(response, challengeId)) {
            throw invalid("Tema 04 returned an invalid content descriptor");
        }
        return Optional.of(response);
    }

    /** Opens a remote attempt. Confirm ambiguous responses with {@link #verify}.
     * @param request stable Motor identity and expected opening data
     * @param organizationId persisted organization of the attempt
     */
    public void provision(TheoreticalAttemptCreationRequest request, UUID organizationId) {
        try {
            ResponseEntity<TheoreticalAttemptCreationResponse> response = calls.post(
                    new Scope(required(calls.routes().attemptCreationPath()), organizationId, null), request,
                    TheoreticalAttemptCreationResponse.class);
            if (response.getStatusCode() != HttpStatus.CREATED && response.getStatusCode() != HttpStatus.OK) {
                throw invalid("Tema 04 returned an unexpected opening status");
            }
            if (!TheoreticalResponseChecks.validOpening(response.getBody(), request)) {
                throw invalid("Tema 04 returned an attempt with a different identity or status");
            }
        } catch (ResourceAccessException failure) {
            // The POST may have committed despite a lost response. The caller verifies by GET.
            LOGGER.debug("Tema 04 opening response lost; confirming by GET", failure);
        } catch (RestClientResponseException failure) {
            TheoreticalAttemptProvisioningException refusal =
                    TheoreticalGatewayFailures.openingRefusal(request, failure);
            if (refusal != null) {
                throw refusal;
            }
        } catch (RestClientException failure) {
            throw unavailable("Tema 04 attempt opening is unavailable", failure);
        }
    }

    /** Confirms the remote attempt is open for the original student and challenge.
     * @param request original identity and expected opening data
     * @param organizationId persisted organization of the attempt
     */
    public void verify(TheoreticalAttemptCreationRequest request, UUID organizationId) {
        TheoreticalAttemptProvisioningStatusResponse status;
        try {
            status = calls.get(new Scope(required(calls.routes().attemptProvisioningStatusPath()),
                    organizationId, request.attemptId()),
                    TheoreticalAttemptProvisioningStatusResponse.class);
        } catch (RestClientException failure) {
            throw unavailable("Tema 04 attempt opening could not be confirmed", failure);
        }
        if (status == null || !request.attemptId().equals(status.attemptId())) {
            throw invalid("Tema 04 returned an invalid attempt confirmation");
        }
        // Same identity with other data, or already closed: contract 409.
        if (!status.confirms(request)) {
            throw new TheoreticalAttemptProvisioningException("THEORETICAL_ATTEMPT_CONFLICT", HttpStatus.CONFLICT,
                    "Tema 04 holds this attempt with a different owner, deadline or lifecycle");
        }
    }

    /** Reads the authoritative submission timestamp when finalized.
     * @param attemptId stable Motor attempt identity
     * @param organizationId persisted organization of the attempt
     * @return timestamp, or empty while the remote attempt is open
     */
    public Optional<Instant> findSubmission(UUID attemptId, UUID organizationId) {
        return findFinalization(attemptId, organizationId)
                .filter(TheoreticalAttemptFinalizedResponse::finalized)
                .map(TheoreticalAttemptFinalizedResponse::submissionDatetime);
    }

    /** Reads the validated finalization state of an attempt.
     * @param attemptId stable Motor attempt identity
     * @param organizationId persisted organization of the attempt
     * @return the finalization state, or empty on 404
     */
    public Optional<TheoreticalAttemptFinalizedResponse> findFinalization(
            UUID attemptId, UUID organizationId) {
        TheoreticalAttemptFinalizedResponse response;
        try {
            response = calls.get(new Scope(required(calls.routes().attemptFinalizedPath()), organizationId, attemptId),
                    TheoreticalAttemptFinalizedResponse.class);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        }
        if (!TheoreticalResponseChecks.validFinalization(response, attemptId)) {
            throw new IllegalStateException("Tema 04 returned an invalid finalization");
        }
        return Optional.of(response);
    }

    // Tema 04 answers 404 both for "no submission yet" and for "no such attempt".
    // Only the THEORY_ATTEMPT_NOT_FOUND code (tpi-theoristcal-challenge#189) proves
    // the second; any other answer, a bare 404 included, is not proof.
    /** Whether Tema 04 no longer holds the attempt at all.
     * @param attemptId stable Motor attempt identity
     * @param organizationId persisted organization of the attempt
     * @return true only when Tema 04 reports the attempt as missing
     */
    public boolean isAttemptMissing(UUID attemptId, UUID organizationId) {
        try {
            calls.probe(new Scope(required(calls.routes().attemptFinalizedPath()), organizationId, attemptId));
            return false;
        } catch (HttpClientErrorException.NotFound missing) {
            return ATTEMPT_NOT_FOUND_CODE.equals(problemCode(missing));
        }
    }

    /** Reads a final grade, treating 404 as not yet graded.
     * @param attemptId stable Motor attempt identity
     * @param organizationId persisted organization of the attempt
     * @return final correction, or empty while there is no grade
     */
    public Optional<TheoreticalCorrectionResponse> findCorrection(UUID attemptId, UUID organizationId) {
        TheoreticalCorrectionResponse response;
        try {
            response = calls.get(new Scope(required(calls.routes().attemptCorrectionPath()), organizationId, attemptId),
                    TheoreticalCorrectionResponse.class);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        }
        if (!TheoreticalResponseChecks.validCorrection(response, attemptId)) {
            throw new IllegalStateException("Tema 04 returned an invalid correction");
        }
        return Optional.of(response);
    }

    /** Copies content; {@link #findCopy} confirms ambiguous outcomes.
     * @param sourceContentId origin challenge identity, addressed in the route
     * @param request expected revision with the stable destination and its professor
     * @param organizationId persisted organization of the copy operation
     * @return confirmed copy on 201 (new) or 200 (replay with the same data)
     */
    @SuppressWarnings("PMD.CommentSize")
    public TheoreticalContentCopyResponse copyContent(
            String sourceContentId, TheoreticalContentCopyRequest request, UUID organizationId) {
        try {
            ResponseEntity<TheoreticalContentCopyResponse> response = calls.post(
                    copyScope(calls.routes().contentCopyPath(), organizationId, sourceContentId), request,
                    TheoreticalContentCopyResponse.class);
            if (response.getStatusCode() != HttpStatus.CREATED && response.getStatusCode() != HttpStatus.OK) {
                throw copyInvalid("Tema 04 returned an unexpected copy status");
            }
            TheoreticalContentCopyResponse copy = response.getBody();
            if (copy == null || !copy.confirms(request.newChallengeId(), request.targetProfessorId())
                    || copy.contentId() == null) {
                throw copyInvalid("Tema 04 returned a copy with a different identity, owner or content");
            }
            return copy;
        } catch (ResourceAccessException failure) {
            // Timeout or network failure: the POST may have committed despite the lost response.
            throw copyUnavailable("Tema 04 copy outcome is unknown", failure);
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode() == HttpStatus.NOT_FOUND) {
                throw new TheoreticalContentCopyException("THEORETICAL_COPY_ORIGIN_INVALID",
                        HttpStatus.NOT_FOUND, "Tema 04 has no content for this origin", failure);
            }
            if (failure.getStatusCode() == HttpStatus.CONFLICT) {
                throw new TheoreticalContentCopyException("THEORETICAL_COPY_CONFLICT",
                        HttpStatus.CONFLICT, "Tema 04 holds this destination with different data", failure);
            }
            if (failure.getStatusCode().is5xxServerError()) {
                throw copyUnavailable("Tema 04 copy is unavailable", failure);
            }
            throw new TheoreticalContentCopyException("THEORETICAL_COPY_REJECTED",
                    HttpStatus.BAD_GATEWAY, "Tema 04 rejected content duplication", failure);
        }
    }

    /** Queries the confirmed copy for a stable destination.
     * A 404 means no confirmed copy yet, so an in-flight POST stays retryable
     * instead of failing.
     * @param expected original request with destination, owner and expected data
     * @param organizationId persisted organization of the copy operation
     * @return confirmed copy, or empty while Tema 04 confirms nothing
     */
    public Optional<TheoreticalContentCopyResponse> findCopy(
            TheoreticalContentCopyRequest expected, UUID organizationId) {
        TheoreticalContentCopyResponse response;
        try {
            response = calls.get(copyScope(calls.routes().contentCopyStatusPath(), organizationId,
                    expected.newChallengeId()), TheoreticalContentCopyResponse.class);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        } catch (RestClientException failure) {
            throw copyUnavailable("Tema 04 copy confirmation is unavailable", failure);
        }
        if (response == null || !response.confirms(expected.newChallengeId(), expected.targetProfessorId())
                || response.contentId() == null) {
            throw copyInvalid("Tema 04 returned an invalid copy confirmation");
        }
        return Optional.of(response);
    }

    private Scope copyScope(String path, UUID organizationId, Object id) {
        String copyScope = calls.routes().copyScope();
        if (!StringUtils.hasText(copyScope)) {
            throw copyUnavailable("Tema 04 copy scope is not configured", null);
        }
        return new Scope(required(path), organizationId, id, copyScope);
    }

    private static TheoreticalContentCopyException copyUnavailable(String detail, Throwable cause) {
        return new TheoreticalContentCopyException("THEORETICAL_COPY_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, detail, cause);
    }

    private static TheoreticalContentCopyException copyInvalid(String detail) {
        return new TheoreticalContentCopyException("THEORETICAL_COPY_INVALID_RESPONSE",
                HttpStatus.BAD_GATEWAY, detail);
    }
}
