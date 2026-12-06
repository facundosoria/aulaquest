package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAuthoringEligibilityException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalChallengeCopyException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalContentExistsResponse;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Authoritative Tema 05 reads for practical challenges through the Gateway.
 */
@Component
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class GatewayPracticalChallengeClient {

    /** Stable code of a confirmed missing student Git identity. */
    private static final String STUDENT_GIT_NOT_CONFIGURED = "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED";

    /** Stable code of unavailable practical content. */
    private static final String PRACTICAL_CONTENT_UNAVAILABLE = "PRACTICAL_CONTENT_UNAVAILABLE";

    /** Bearer prefix of the service authorization header. */
    private static final String BEARER = "Bearer ";

    /** Logs skipped grading plan guards without exposing upstream bodies. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayPracticalChallengeClient.class);

    /** Structured problem member carrying the stable code. */
    private static final String PROBLEM_CODE = "code";

    /** Gateway HTTP client. */
    private final RestClient client;
    /** Service JWT token provider. */
    private final GatewayServiceTokenProvider tokens;
    /** Tema 05 audience and scope configuration. */
    private final PracticalChallengeGatewayProperties properties;
    /** Gateway route template for checking content existence. */
    private final String contentExistsPath;
    /** Gateway route template for the professor Git authoring eligibility preflight. */
    private final String eligibilityPath;
    /** Scope Tema 05 requires for the professor and student Git preflights. */
    private final String eligibilityScope;
    /** Gateway route template for the student Git workspace eligibility preflight. */
    private final String studentGitEligibilityPath;

    /**
     * Creates the authenticated practical challenge client.
     * @param gatewayClient configured Gateway client
     * @param tokenProvider service token provider
     * @param gatewayProperties Tema 05 settings
     * @param path content-exists route template
     * @param authoringEligibilityPath Git authoring eligibility route template
     * @param studentEligibilityPath student Git workspace eligibility route template
     * @param gitEligibilityScope scope required by the Git eligibility routes
     */
    public GatewayPracticalChallengeClient(
            RestClient gatewayClient,
            GatewayServiceTokenProvider tokenProvider,
            PracticalChallengeGatewayProperties gatewayProperties,
            @Value("${app.practical-challenge.content-exists-path:}") String path,
            @Value("${app.practical-challenge.git-authoring-eligibility-path:}") String authoringEligibilityPath,
            @Value("${app.practical-challenge.student-git-eligibility-path:}") String studentEligibilityPath,
            @Value("${app.practical-challenge.eligibility-scope:practical-challenge.git-authoring-eligibility.read}")
            String gitEligibilityScope) {
        this.client = gatewayClient;
        this.tokens = tokenProvider;
        this.properties = gatewayProperties;
        this.contentExistsPath = path;
        this.eligibilityPath = authoringEligibilityPath;
        this.studentGitEligibilityPath = studentEligibilityPath;
        this.eligibilityScope = StringUtils.hasText(gitEligibilityScope) ? gitEligibilityScope : properties.scope();
    }

    /**
     * Reads whether a practical challenge has persisted content in Tema 05.
     *
     * @param challengeId Motor challenge identity
     * @return true if Tema 05 confirms persisted content, false otherwise
     */
    public boolean contentExists(UUID challengeId) {
        return contentExists(challengeId, null);
    }

    /** Reads persisted content in the owning organization.
     * @param challengeId Motor challenge identity
     * @param organizationId organization owning the challenge
     * @return whether content exists
     */
    public boolean contentExists(UUID challengeId, UUID organizationId) {
        return contentExistsResponse(challengeId, organizationId).contentExists();
    }

    /**
     * Tells whether Tema 05 reports an active grading plan for the challenge. An unreachable or older
     * Tema 05 answers {@code false}: the check is a guard for the creator, never a reason to block a
     * publication that Tema 05 itself would still refuse at attempt start. The 20 s HTTP default still
     * applies, but callers run this before taking a row lock, so it never holds one.
     * @param challengeId Motor challenge identity
     * @param organizationId organization owning the challenge
     * @return true only when Tema 05 explicitly reports an active plan
     */
    public boolean hasActiveGradingPlan(UUID challengeId, UUID organizationId) {
        try {
            return Boolean.TRUE.equals(
                    contentExistsResponse(challengeId, organizationId).gradingPlanActive());
        } catch (PracticalAttemptProvisioningException | ServiceTokenUnavailableException unavailable) {
            LOGGER.warn("Skipped the grading plan guard of challengeId={}: Tema 05 content "
                    + "confirmation is unavailable", challengeId);
            return false;
        } catch (IllegalStateException invalid) {
            LOGGER.warn("Skipped the grading plan guard of challengeId={}: Tema 05 returned an "
                    + "invalid content confirmation", challengeId);
            return false;
        }
    }

    private PracticalContentExistsResponse contentExistsResponse(UUID challengeId, UUID organizationId) {
        if (!StringUtils.hasText(contentExistsPath)) {
            throw new PracticalAttemptProvisioningException(
                    PRACTICAL_CONTENT_UNAVAILABLE,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tema 05 content-exists route is not configured");
        }
        PracticalContentExistsResponse response;
        try {
            String token = organizationId == null ? tokens.tokenFor(properties.serviceId(), properties.scope())
                    : tokens.tokenFor(properties.serviceId(), properties.scope(), organizationId);
            response = client.get()
                    .uri(contentExistsPath, challengeId)
                    .header(HttpHeaders.AUTHORIZATION, BEARER + token)
                    .retrieve()
                    .body(PracticalContentExistsResponse.class);
        } catch (HttpClientErrorException.NotFound missing) {
            return new PracticalContentExistsResponse(challengeId, false, null);
        } catch (ServiceTokenUnavailableException | RestClientException failure) {
            throw new PracticalAttemptProvisioningException(
                    PRACTICAL_CONTENT_UNAVAILABLE,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Tema 05 content confirmation is unavailable",
                    failure);
        }
        if (response == null || !challengeId.equals(response.challengeId())) {
            throw new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_INVALID_RESPONSE",
                    HttpStatus.BAD_GATEWAY, "Tema 05 returned an invalid content confirmation");
        }
        return response;
    }

    /**
     * Confirms that the authenticated professor can author practical challenges.
     * Only an empty 204 permits continuing; a coherent known 422 keeps its
     * stable code, and every other answer becomes a sanitized dependency failure.
     *
     * @param professorId authenticated professor identity
     * @param organizationId organization of the authoring request
     */
    public void requireProfessorGitIdentity(UUID professorId, UUID organizationId) {
        if (!StringUtils.hasText(eligibilityPath)) {
            throw PracticalAuthoringEligibilityException.unavailable(null);
        }
        String token;
        try {
            token = tokens.tokenFor(properties.serviceId(), eligibilityScope, organizationId);
        } catch (RuntimeException failure) {
            throw PracticalAuthoringEligibilityException.unavailable(failure);
        }
        try {
            client.get()
                    .uri(eligibilityPath, professorId)
                    .header(HttpHeaders.AUTHORIZATION, BEARER + token)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status == HttpStatus.NO_CONTENT.value()) {
                            if (response.getBody().readNBytes(1).length > 0) {
                                throw PracticalAuthoringEligibilityException.unavailable(null);
                            }
                            return null;
                        }
                        if (status == HttpStatus.UNPROCESSABLE_ENTITY.value()
                                && PracticalProblemParser.isProfessorGitNotConfigured(response)) {
                            throw PracticalAuthoringEligibilityException.gitNotConfigured();
                        }
                        throw PracticalAuthoringEligibilityException.unavailable(null);
                    });
        } catch (PracticalAuthoringEligibilityException known) {
            throw known;
        } catch (RuntimeException failure) {
            throw PracticalAuthoringEligibilityException.unavailable(failure);
        }
    }

    /**
     * Confirms that a student can receive a course workspace before Motor creates any
     * attempt row. Only an empty 204 permits continuing; a coherent known missing-Git
     * 422 is forwarded with its original problem and every other answer fails closed.
     *
     * @param studentId authenticated student identity
     * @param courseId course or cohort that owns the opening
     * @param challengeId practical challenge being opened
     * @param organizationId organization of the opening
     */
    public void requireStudentGitIdentity(UUID studentId, UUID courseId, UUID challengeId, UUID organizationId) {
        if (!StringUtils.hasText(studentGitEligibilityPath)) {
            throw studentEligibilityUnavailable(null);
        }
        String token;
        try {
            token = tokens.tokenFor(properties.serviceId(), eligibilityScope, organizationId);
        } catch (RuntimeException failure) {
            throw studentEligibilityUnavailable(failure);
        }
        try {
            ResponseEntity<Void> response = client.get()
                    .uri(studentGitEligibilityPath
                                    + "?course_id={courseId}&practical_challenge_id={challengeId}",
                            studentId, courseId, challengeId)
                    .header(HttpHeaders.AUTHORIZATION, BEARER + token)
                    .retrieve()
                    .toBodilessEntity();
            Long contentLength = response.getHeaders().getContentLength();
            if (response.getStatusCode().value() != HttpStatus.NO_CONTENT.value()
                    || (contentLength != null && contentLength > 0)) {
                throw studentEligibilityUnavailable(null);
            }
        } catch (RestClientResponseException rejection) {
            ProblemDetail problem = PracticalProblemParser.parse(rejection);
            if (problem != null
                    && STUDENT_GIT_NOT_CONFIGURED.equals(problem.getProperties().get(PROBLEM_CODE))) {
                String retryAfter = rejection.getResponseHeaders() == null
                        ? null : rejection.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
                throw new PracticalAttemptProblemException(
                        HttpStatus.BAD_GATEWAY, problem, retryAfter, rejection);
            }
            throw studentEligibilityUnavailable(rejection);
        } catch (RestClientException failure) {
            throw studentEligibilityUnavailable(failure);
        }
    }

    private static PracticalAttemptProvisioningException studentEligibilityUnavailable(Throwable cause) {
        return new PracticalAttemptProvisioningException("PRACTICAL_STUDENT_GIT_ELIGIBILITY_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE,
                "Tema 05 student Git eligibility could not be verified", cause);
    }

    /**
     * Copies a practical challenge into a new destination challenge. Tema 05 treats
     * the destination as the idempotency key, so a replay answers the same repository.
     *
     * @param request origin, destination, revision and target professor
     * @param organizationId organization owning both challenges
     * @return copied repository confirmed by Tema 05
     */
    public PracticalChallengeCopyResponse copyChallenge(
            PracticalChallengeCopyRequest request, UUID organizationId) {
        if (!StringUtils.hasText(properties.challengeCopyPath())) {
            throw unavailableCopy("Tema 05 challenge-copy route is not configured", null);
        }
        if (!StringUtils.hasText(properties.copyScope())) {
            throw unavailableCopy("Tema 05 challenge-copy scope is not configured", null);
        }
        String token;
        try {
            token = tokens.tokenFor(properties.serviceId(), properties.copyScope(), organizationId);
        } catch (RuntimeException failure) {
            throw unavailableCopy("Tema 05 copy credentials are unavailable", failure);
        }
        try {
            ResponseEntity<PracticalChallengeCopyResponse> response = client.post()
                    .uri(properties.challengeCopyPath())
                    .header(HttpHeaders.AUTHORIZATION, BEARER + token)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .toEntity(PracticalChallengeCopyResponse.class);
            if (response.getStatusCode().value() != HttpStatus.CREATED.value()
                    && response.getStatusCode().value() != HttpStatus.OK.value()) {
                throw invalidCopy("Tema 05 returned an unexpected copy status");
            }
            PracticalChallengeCopyResponse copy = response.getBody();
            if (copy == null || !copy.confirms(request.destinationChallengeId())) {
                throw invalidCopy("Tema 05 returned a copy for a different destination");
            }
            return copy;
        } catch (HttpClientErrorException.NotFound missing) {
            // An older Tema 05 does not serve the route yet: the copy stays pending and is retried until it does.
            throw unavailableCopy("Tema 05 does not serve the challenge-copy route", missing);
        } catch (HttpClientErrorException.Conflict conflict) {
            throw new PracticalChallengeCopyException("PRACTICAL_COPY_CONFLICT", HttpStatus.CONFLICT,
                    "Tema 05 holds this destination with different data", conflict);
        } catch (RestClientResponseException failure) {
            if (failure.getStatusCode().is5xxServerError()) {
                throw unavailableCopy("Tema 05 challenge copy is unavailable", failure);
            }
            throw new PracticalChallengeCopyException("PRACTICAL_COPY_REJECTED", HttpStatus.BAD_GATEWAY,
                    "Tema 05 rejected the challenge copy", failure);
        } catch (RestClientException failure) {
            throw unavailableCopy("Tema 05 challenge copy is unavailable", failure);
        }
    }

    private static PracticalChallengeCopyException unavailableCopy(String detail, Throwable cause) {
        return new PracticalChallengeCopyException("PRACTICAL_COPY_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, detail, cause);
    }

    private static PracticalChallengeCopyException invalidCopy(String detail) {
        return new PracticalChallengeCopyException("PRACTICAL_COPY_INVALID_RESPONSE",
                HttpStatus.BAD_GATEWAY, detail);
    }
}
