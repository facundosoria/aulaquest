package ar.edu.utn.frc.tup.p4.clients;

import ar.edu.utn.frc.tup.p4.services.courseCohort.CalibrationStatusException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the active calibration from LLM Evaluation through the API Gateway,
 * with a service token carrying the calibration read scope. An empty 404 means
 * "no active calibration"; any other failure means it could not be verified.
 */
@Component
@ConditionalOnProperty(name = "app.llm.active-calibration-client",
        havingValue = "gateway", matchIfMissing = true)
public class GatewayActiveCalibrationClient implements ActiveCalibrationClient {

    /** Audience of the token: the LLM service id. */
    private final String targetAudience;

    /** Scope that allows reading the calibration status. */
    private final String calibrationScope;

    /** Client pointed at the gateway with the short calibration timeout. */
    private final RestClient http;

    /** Provides the cached service token for (audience, scope). */
    private final ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider tokenProvider;

    /**
     * Creates the client.
     *
     * @param llmRestClient client whose base URL is the gateway
     * @param serviceTokenProvider provider of cached service tokens
     * @param audience LLM service id used as token audience
     * @param scope scope that allows reading the calibration status
     */
    public GatewayActiveCalibrationClient(
            @Qualifier("llmRestClient") RestClient llmRestClient,
            ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider serviceTokenProvider,
            @Value("${app.llm.audience:llm-service}") String audience,
            @Value("${app.llm.calibration-scope:llm.calibration.read}") String scope) {
        this.http = llmRestClient;
        this.tokenProvider = serviceTokenProvider;
        this.targetAudience = audience;
        this.calibrationScope = scope;
    }

    /**
     * Asks LLM Evaluation for the calibration in force of the cohort.
     *
     * @param courseCohortId cohort to check
     * @param organizationId persisted organization that owns the cohort
     * @return the active calibration, or empty when LLM reports 404
     */
    @Override
    public Optional<ActiveCalibration> findActive(UUID courseCohortId, UUID organizationId) {
        if (organizationId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
        }
        try {
            Map<?, ?> response = http.get()
                    .uri("/api/llm/courses/{courseId}/active-calibration?organization_id={organizationId}",
                            courseCohortId, organizationId)
                    .header("Authorization", "Bearer "
                            + tokenProvider.token(targetAudience, List.of(calibrationScope), null, organizationId))
                    .retrieve()
                    .body(Map.class);
            return Optional.of(toCalibration(courseCohortId, response));
        } catch (HttpClientErrorException.NotFound notFound) {
            // LLM answers "no active calibration" with an empty 404. A 404 with a
            // body comes from the gateway (route-not-found) and is not an answer.
            if (notFound.getResponseBodyAsByteArray().length == 0) {
                return Optional.empty();
            }
            throw CalibrationStatusException.unverifiable(notFound);
        } catch (RuntimeException exception) {
            throw CalibrationStatusException.unverifiable(exception);
        }
    }

    private ActiveCalibration toCalibration(UUID requestedCohortId, Map<?, ?> response) {
        if (response == null) {
            throw new IllegalStateException("LLM Evaluation returned an empty calibration body");
        }
        UUID cohortId = uuidOr(response.get("course_id"), requestedCohortId);
        UUID runId = uuidOr(response.get("calibration_run_id"), null);
        Instant activatedAt = instantOrNull(response.get("activated_at"));
        if (runId == null || activatedAt == null) {
            throw new IllegalStateException(
                    "LLM Evaluation returned an incomplete active calibration");
        }
        return new ActiveCalibration(cohortId, runId, activatedAt);
    }

    private UUID uuidOr(Object value, UUID fallback) {
        return value == null ? fallback : UUID.fromString(String.valueOf(value));
    }

    private Instant instantOrNull(Object value) {
        return value == null ? null : Instant.parse(String.valueOf(value));
    }
}
