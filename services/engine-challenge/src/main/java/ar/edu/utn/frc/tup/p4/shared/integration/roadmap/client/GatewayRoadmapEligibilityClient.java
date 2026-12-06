package ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.RoadmapUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.error.StudentNotEligibleException;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityEnvelope;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Calls the Roadmap eligibility endpoint through the Gateway. */
@SuppressWarnings("PMD.CommentSize")
@Service
public final class GatewayRoadmapEligibilityClient implements RoadmapEligibilityClient {

    /** Marker of a read that does not start the node; absent means START, as the Roadmap contract defines. */
    private static final String PREVIEW_QUERY = "?intent=PREVIEW";

    /** Gateway HTTP client. */
    private final RestClient gatewayRestClient;
    /** Service-token provider. */
    private final GatewayServiceTokenProvider tokenProvider;
    /** Configured Roadmap eligibility route. */
    private final String eligibilityPath;
    /** Destination service id used as token audience. */
    private final String destinationServiceId;
    /** Scope required by the Roadmap eligibility endpoint. */
    private final String destinationScope;
    /** Creates the Gateway adapter.
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param path configured Roadmap eligibility route
     * @param serviceId Roadmap service id
     * @param scope configured Roadmap eligibility scope
     */
    public GatewayRoadmapEligibilityClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            @Value("${app.roadmap.eligibility-path:/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility}")
            String path,
            @Value("${app.roadmap.service-id:roadmap-service}") String serviceId,
            @Value("${app.roadmap.scope:roadmap.gate.read}") String scope) {
        this.gatewayRestClient = client;
        this.tokenProvider = provider;
        this.eligibilityPath = path;
        this.destinationServiceId = serviceId;
        this.destinationScope = scope;
    }

    /**
     * Calls Roadmap GET eligibility endpoint through the Gateway.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @param nodeId node identifier
     * @return Roadmap decision
     */
    @Override
    public RoadmapEligibilityResponse check(UUID studentId, UUID courseId, UUID nodeId) {
        return read(studentId, courseId, nodeId, false);
    }

    /**
     * Same call with {@code intent=PREVIEW}: a read that must not register a start in Roadmap.
     *
     * @param studentId student identifier
     * @param courseId course identifier
     * @param nodeId node identifier
     * @return Roadmap decision
     */
    @Override
    public RoadmapEligibilityResponse checkPreview(UUID studentId, UUID courseId, UUID nodeId) {
        return read(studentId, courseId, nodeId, true);
    }

    private RoadmapEligibilityResponse read(UUID studentId, UUID courseId, UUID nodeId, boolean preview) {
        if (eligibilityPath == null || eligibilityPath.isBlank()) {
            throw new RoadmapUnavailableException();
        }
        try {
            RestClient.RequestHeadersSpec<?> requestSpec = createRequestSpec(studentId, courseId, nodeId, preview);
            RoadmapEligibilityEnvelope envelope = requestSpec
                    .retrieve()
                    .onStatus(status -> status.value() == HttpStatus.FORBIDDEN.value(),
                            (request, httpResponse) -> {
                                throw new StudentNotEligibleException();
                            })
                    .body(RoadmapEligibilityEnvelope.class);

            if (envelope == null || !envelope.success() || envelope.data() == null) {
                throw new RoadmapUnavailableException();
            }
            return envelope.data();
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == HttpStatus.NOT_FOUND.value()) {
                throw new RoadmapResourceNotFoundException(exception);
            }
            throw new RoadmapUnavailableException(exception);
        } catch (ServiceTokenUnavailableException | RestClientException exception) {
            throw new RoadmapUnavailableException(exception);
        }
    }

    private RestClient.RequestHeadersSpec<?> createRequestSpec(
            UUID studentId, UUID courseId, UUID nodeId, boolean preview) {
        Map<String, Object> uriVariables = Map.of(
                "courseId", courseId,
                "studentId", studentId,
                "nodeId", nodeId
        );
        String resolvedPath = resolvePath();
        String query = preview ? PREVIEW_QUERY : "";
        RestClient.RequestHeadersSpec<?> spec;
        if (resolvedPath.contains("{courseId}")
                && resolvedPath.contains("{studentId}")
                && resolvedPath.contains("{nodeId}")) {
            spec = gatewayRestClient.get().uri(resolvedPath + query, uriVariables);
        } else {
            String separator = resolvedPath.endsWith("/") ? "" : "/";
            spec = gatewayRestClient.get()
                    .uri(resolvedPath + separator
                            + "courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility" + query,
                            uriVariables);
        }
        // No X-User-Id header: the Gateway strips it as a reserved identity header on every
        // route, so Roadmap never receives it; the student travels in the path, and the
        // service token carries the service identity.
        return applyAuthHeader(spec, destinationScope);
    }

    private String resolvePath() {
        if (eligibilityPath.contains("/autorizaciones/apertura")) {
            return eligibilityPath.replace(
                    "/autorizaciones/apertura",
                    "/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility");
        }
        return eligibilityPath;
    }

    private RestClient.RequestHeadersSpec<?> applyAuthHeader(RestClient.RequestHeadersSpec<?> spec, String scope) {
        if (destinationServiceId != null && !destinationServiceId.isBlank()
                && scope != null && !scope.isBlank()
                && tokenProvider != null) {
            String serviceToken = tokenProvider.tokenFor(destinationServiceId, scope);
            if (serviceToken != null && !serviceToken.isBlank()) {
                return spec.header(HttpHeaders.AUTHORIZATION, "Bearer " + serviceToken);
            }
        }
        return spec;
    }
}
