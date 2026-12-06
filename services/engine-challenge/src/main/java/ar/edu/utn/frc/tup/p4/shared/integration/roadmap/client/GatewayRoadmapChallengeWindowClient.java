package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindowEnvelope;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Calls the Roadmap challenge-window endpoint through the Gateway. */
@SuppressWarnings("PMD.CommentSize")
@Service
public final class GatewayRoadmapChallengeWindowClient implements RoadmapChallengeWindowClient {

    /** Suffix appended when the configured route has no placeholders. */
    private static final String WINDOW_SUFFIX = "/courses/{courseCohortId}/challenges/{challengeId}/window";

    /** Gateway HTTP client. */
    private final RestClient gatewayRestClient;
    /** Service-token provider. */
    private final GatewayServiceTokenProvider tokenProvider;
    /** Configured Roadmap window route. */
    private final String windowPath;
    /** Destination service id used as token audience. */
    private final String destinationServiceId;
    /** Scope required by the Roadmap window endpoint. */
    private final String windowScope;

    /** Creates the Gateway adapter.
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param windowRoute configured Roadmap window route
     * @param serviceId Roadmap service id
     * @param restrictionsScope configured Roadmap window scope
     */
    public GatewayRoadmapChallengeWindowClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            @Value("${app.roadmap.window-path:/api/roadmap/courses/{courseCohortId}/challenges/{challengeId}/window}")
            String windowRoute,
            @Value("${app.roadmap.service-id:roadmap-service}") String serviceId,
            @Value("${app.roadmap.window-scope:roadmap.restrictions.read}") String restrictionsScope) {
        gatewayRestClient = client;
        tokenProvider = provider;
        windowPath = windowRoute;
        destinationServiceId = serviceId;
        windowScope = restrictionsScope;
    }

    /**
     * Calls Roadmap for the window attached to the specific challenge node.
     *
     * @param courseCohortId course cohort that owns the node
     * @param challengeId challenge attached to that node
     * @param nodeId Roadmap node being opened
     * @return resolved window
     */
    @Override
    public RoadmapChallengeWindow window(UUID courseCohortId, UUID challengeId, UUID nodeId) {
        if (windowPath == null || windowPath.isBlank()) {
            throw new RoadmapUnavailableException();
        }
        try {
            Map<String, Object> uriVariables = Map.of(
                    "courseCohortId", courseCohortId,
                    "challengeId", challengeId,
                    "nodeId", nodeId);
            String route = resolveWindowPath();
            String separator = route.contains("?") ? "&" : "?";
            RestClient.RequestHeadersSpec<?> requestSpec = applyAuthHeader(
                    gatewayRestClient.get().uri(route + separator + "node_id={nodeId}", uriVariables));
            RoadmapChallengeWindowEnvelope envelope = requestSpec.retrieve()
                    .body(RoadmapChallengeWindowEnvelope.class);
            if (envelope == null || !envelope.success() || envelope.data() == null) {
                throw new RoadmapUnavailableException();
            }
            RoadmapChallengeWindow response = envelope.data();
            if (!courseCohortId.equals(response.courseCohortId())
                    || !challengeId.equals(response.challengeId())) {
                throw new RoadmapUnavailableException();
            }
            return response;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new RoadmapResourceNotFoundException(exception);
            }
            throw new RoadmapUnavailableException(exception);
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw new RoadmapUnavailableException(exception);
        }
    }

    private String resolveWindowPath() {
        if (windowPath.contains("{courseCohortId}") && windowPath.contains("{challengeId}")) {
            return windowPath;
        }
        String separator = windowPath.endsWith("/") ? "" : "/";
        return windowPath + separator + WINDOW_SUFFIX.substring(1);
    }

    private RestClient.RequestHeadersSpec<?> applyAuthHeader(RestClient.RequestHeadersSpec<?> spec) {
        if (destinationServiceId != null && !destinationServiceId.isBlank()
                && windowScope != null && !windowScope.isBlank()
                && tokenProvider != null) {
            String serviceToken = tokenProvider.tokenFor(destinationServiceId, windowScope);
            if (serviceToken != null && !serviceToken.isBlank()) {
                return spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken);
            }
        }
        return spec;
    }
}
