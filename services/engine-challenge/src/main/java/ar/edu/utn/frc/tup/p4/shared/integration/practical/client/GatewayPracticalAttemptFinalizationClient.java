package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalProblemResponse;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Retrieves the actual submission time from Tema 05 after a finalization event. */
@Component
public class GatewayPracticalAttemptFinalizationClient {

    /** Tema 05 problem code of an attempt it does not hold. */
    private static final String ATTEMPT_NOT_FOUND_CODE = "PRACTICAL_ATTEMPT_NOT_FOUND";

    /** Platform Gateway client. */
    private final RestClient client;
    /** Service credentials for Tema 05. */
    private final GatewayServiceTokenProvider tokenProvider;
    /** Service audience and scope. */
    private final PracticalChallengeGatewayProperties properties;
    /** Gateway path template of the finalized-attempt query. */
    private final String finalizedPath;

    /** Creates the authenticated query adapter.
     * @param gatewayClient configured Gateway client
     * @param provider service token provider
     * @param gatewayProperties Tema 05 credentials
     * @param path Gateway route template
     */
    public GatewayPracticalAttemptFinalizationClient(
            RestClient gatewayClient,
            GatewayServiceTokenProvider provider,
            PracticalChallengeGatewayProperties gatewayProperties,
            @Value("${app.practical-challenge.attempt-finalized-path:}") String path) {
        this.client = gatewayClient;
        this.tokenProvider = provider;
        this.properties = gatewayProperties;
        this.finalizedPath = path;
    }

    /** Verifies the remote attempt and returns its actual submission instant.
     * @param attemptId Motor attempt ID
     * @return timestamp supplied by Tema 05
     */
    public Instant submittedAt(UUID attemptId) {
        return findSubmission(attemptId).orElseThrow(() ->
                new IllegalStateException("Tema 05 has not finalized this attempt"));
    }

    /** Requires the submission timestamp in the authenticated organization.
     * @param attemptId Motor attempt identifier
     * @param organizationId organization owning the attempt
     * @return timestamp supplied by Tema 05
     */
    public Instant submittedAt(UUID attemptId, UUID organizationId) {
        return findSubmission(attemptId, organizationId).orElseThrow(() ->
                new IllegalStateException("Tema 05 has not finalized this attempt"));
    }

    /** Looks up delivery without treating an open remote attempt as an error.
     * @param attemptId Motor attempt identifier
     * @return actual submission instant, or empty while still open
     */
    public Optional<Instant> findSubmission(UUID attemptId) {
        return findSubmission(attemptId, null);
    }

    /** Looks up delivery in the owning organization.
     * @param attemptId Motor attempt identifier
     * @param organizationId organization owning the attempt
     * @return actual submission instant, or empty while still open
     */
    public Optional<Instant> findSubmission(UUID attemptId, UUID organizationId) {
        String path = requiredPath();
        PracticalAttemptFinalizedResponse response;
        try {
            response = client.get()
                    .uri(path, attemptId)
                    .header(HttpHeaders.AUTHORIZATION, authorization(organizationId))
                    .retrieve()
                    .body(PracticalAttemptFinalizedResponse.class);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        }
        if (response == null || !attemptId.equals(response.attemptId())) {
            throw new IllegalStateException("Tema 05 did not confirm this attempt's submission timestamp");
        }
        if (!response.finalized()) {
            return Optional.empty();
        }
        if (response.submissionDatetime() == null) {
            throw new IllegalStateException("A finalized attempt must have a submission timestamp");
        }
        return Optional.of(response.submissionDatetime());
    }

    // Tema 05 answers an open attempt with finalized=false, so a 404 means
    // the attempt is gone. Only PRACTICAL_ATTEMPT_NOT_FOUND proves it: a bare
    // 404 can be a route or Gateway miss.
    /** Whether Tema 05 no longer holds the attempt at all.
     * @param attemptId Motor attempt identifier
     * @param organizationId organization owning the attempt
     * @return true only when Tema 05 reports the attempt as missing
     */
    public boolean isAttemptMissing(UUID attemptId, UUID organizationId) {
        String path = requiredPath();
        try {
            client.get()
                    .uri(path, attemptId)
                    .header(HttpHeaders.AUTHORIZATION, authorization(organizationId))
                    .retrieve()
                    .toBodilessEntity();
            return false;
        } catch (HttpClientErrorException.NotFound missing) {
            return ATTEMPT_NOT_FOUND_CODE.equals(problemCode(missing));
        }
    }

    private String requiredPath() {
        if (!StringUtils.hasText(finalizedPath)) {
            throw new IllegalStateException("Tema 05 finalized-attempt route is not configured");
        }
        return finalizedPath;
    }

    private String authorization(UUID organizationId) {
        String token = organizationId == null ? tokenProvider.tokenFor(properties.serviceId(), properties.scope())
                : tokenProvider.tokenFor(properties.serviceId(), properties.scope(), organizationId);
        return "Bearer " + token;
    }

    private static String problemCode(RestClientResponseException exception) {
        try {
            PracticalProblemResponse problem = exception.getResponseBodyAs(PracticalProblemResponse.class);
            return problem == null ? null : problem.code();
        } catch (RestClientException | IllegalStateException unreadable) {
            return null;
        }
    }
}
