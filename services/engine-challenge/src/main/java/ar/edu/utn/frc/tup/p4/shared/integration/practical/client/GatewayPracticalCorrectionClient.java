package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalCorrectionSummaryResponse;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/** Reads persisted corrections through the Gateway with service credentials. */
@Component
@SuppressWarnings("PMD.CommentSize")
public class GatewayPracticalCorrectionClient {
    /** Longest Accept-Language value forwarded to Tema 05. */
    private static final int MAX_LANGUAGE_LENGTH = 100;

    /** Shared bounded-time HTTP client. */
    private final RestClient client;
    /** Local recovery decoder preserves exact grading-plan numbers without changing Boot's mapper. */
    private final ObjectMapper correctionMapper;
    /** Service JWT provider. */
    private final GatewayServiceTokenProvider tokens;
    /** Tema 05 audience and scope. */
    private final PracticalChallengeGatewayProperties properties;
    /** Correction GET route. */
    private final String path;
    /** Correction-by-identifier GET route (#316). */
    private final String byIdPath;
    /** Latest-correction summary GET route (#316). */
    private final String summaryPath;

    /** Creates the recovery and feedback adapter.
     * @param http Gateway client
     * @param provider token provider
     * @param settings service identity
     * @param correctionPath correction route
     * @param correctionByIdPath correction-by-identifier route
     * @param correctionSummaryPath latest-correction summary route
     * @param mapper Boot-configured response mapper
     */
    public GatewayPracticalCorrectionClient(RestClient http, GatewayServiceTokenProvider provider,
            PracticalChallengeGatewayProperties settings,
            @Value("${app.practical-challenge.attempt-correction-path:}") String correctionPath,
            @Value("${app.practical-challenge.correction-by-id-path:}") String correctionByIdPath,
            @Value("${app.practical-challenge.correction-summary-path:}") String correctionSummaryPath,
            ObjectMapper mapper) {
        client = http;
        correctionMapper = mapper.rebuild().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();
        tokens = provider;
        properties = settings;
        path = correctionPath;
        byIdPath = correctionByIdPath;
        summaryPath = correctionSummaryPath;
    }

    /** Reads a final or pending correction; 404 means nothing available yet.
     * @param attemptId expected attempt identity
     * @return correction when available
     */
    public Optional<PracticalCorrectionResponse> find(UUID attemptId) {
        return find(attemptId, null);
    }

    /** Reads a correction in the owning organization.
     * @param attemptId expected attempt identity
     * @param organizationId organization owning the attempt
     * @return correction when available
     */
    public Optional<PracticalCorrectionResponse> find(UUID attemptId, UUID organizationId) {
        if (!StringUtils.hasText(path)) {
            throw new IllegalStateException("Practical correction recovery route is not configured");
        }
        try {
            String body = client.get().uri(path, attemptId)
                    .header(HttpHeaders.AUTHORIZATION, bearer(organizationId))
                    .retrieve().body(String.class);
            PracticalCorrectionResponse response = body == null ? null
                    : correctionMapper.readValue(body, PracticalCorrectionResponse.class);
            if (response == null || !attemptId.equals(response.attemptId())
                    || !StringUtils.hasText(response.status())) {
                throw new IllegalStateException("Practical correction response has invalid identity or status");
            }
            return Optional.of(response);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        } catch (JacksonException invalid) {
            throw new RestClientException("Cannot read practical correction response", invalid);
        }
    }

    /** Reads one stored correction by its identifier, in the requested language (#316).
     * @param attemptId attempt the correction must belong to
     * @param correctionId stored correction identifier
     * @param language Accept-Language to forward, or null
     * @return the correction, or empty when Tema 05 does not have it
     */
    public Optional<PracticalCorrectionDetailResponse> findById(
            UUID attemptId, String correctionId, String language) {
        return findById(attemptId, correctionId, language, null);
    }

    /** Reads a stored correction by its identifier in the owning organization.
     * @param attemptId attempt the correction must belong to
     * @param correctionId stored correction identifier
     * @param language Accept-Language to forward, or null
     * @param organizationId organization owning the attempt
     * @return the correction, or empty when Tema 05 does not have it
     */
    public Optional<PracticalCorrectionDetailResponse> findById(
            UUID attemptId, String correctionId, String language, UUID organizationId) {
        requireRoute(byIdPath, "Practical correction-by-id route is not configured");
        try {
            PracticalCorrectionDetailResponse response = client.get().uri(byIdPath, attemptId, correctionId)
                    .headers(headers -> headers(headers, language, organizationId))
                    .retrieve().body(PracticalCorrectionDetailResponse.class);
            if (response == null || !correctionId.equals(response.correctionId())
                    || !attemptId.toString().equals(response.attemptId())) {
                throw new IllegalStateException("Practical correction response has another identity");
            }
            return Optional.of(response);
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        }
    }

    /** Reads Tema 05's summary of the latest correction, in the requested language (#316).
     * @param attemptId attempt to summarize
     * @param language Accept-Language to forward, or null
     * @return the summary, or empty when Tema 05 has none
     */
    public Optional<PracticalCorrectionSummaryResponse> findSummary(UUID attemptId, String language) {
        return findSummary(attemptId, language, null);
    }

    /** Reads the latest correction summary in the owning organization.
     * @param attemptId attempt to summarize
     * @param language Accept-Language to forward, or null
     * @param organizationId organization owning the attempt
     * @return the summary, or empty when Tema 05 has none
     */
    public Optional<PracticalCorrectionSummaryResponse> findSummary(
            UUID attemptId, String language, UUID organizationId) {
        requireRoute(summaryPath, "Practical correction summary route is not configured");
        try {
            return Optional.ofNullable(client.get().uri(summaryPath, attemptId)
                    .headers(headers -> headers(headers, language, organizationId))
                    .retrieve().body(PracticalCorrectionSummaryResponse.class));
        } catch (HttpClientErrorException.NotFound missing) {
            return Optional.empty();
        }
    }

    private void headers(HttpHeaders headers, String language, UUID organizationId) {
        headers.set(HttpHeaders.AUTHORIZATION, bearer(organizationId));
        if (StringUtils.hasText(language) && language.length() <= MAX_LANGUAGE_LENGTH) {
            headers.set(HttpHeaders.ACCEPT_LANGUAGE, language);
        }
    }

    private String bearer(UUID organizationId) {
        String token = organizationId == null ? tokens.tokenFor(properties.serviceId(), properties.scope())
                : tokens.tokenFor(properties.serviceId(), properties.scope(), organizationId);
        return "Bearer " + token;
    }

    private static void requireRoute(String route, String message) {
        if (!StringUtils.hasText(route)) {
            throw new IllegalStateException(message);
        }
    }
}
