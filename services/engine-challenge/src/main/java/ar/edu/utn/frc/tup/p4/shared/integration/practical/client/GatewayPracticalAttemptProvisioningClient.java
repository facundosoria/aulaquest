package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationResponse;
import java.util.UUID;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Calls Tema 05 attempt creation through the platform Gateway. */
@Component
public class GatewayPracticalAttemptProvisioningClient implements PracticalAttemptProvisioningClient {

    /** Diagnostic logger for upstream rejections. */
    private static final Logger LOGGER = LoggerFactory.getLogger(GatewayPracticalAttemptProvisioningClient.class);

    /** Maximum characters of an upstream error body written to the log. */
    private static final int MAX_LOGGED_BODY = 300;

    /** Contract member with the stable problem code. */
    private static final String CODE = "code";

    /** Validated 503 codes that retrying cannot fix, so they are treated as definitive. */
    private static final Set<String> PERMANENT_UNAVAILABLE_CODES = Set.of(
            "PRACTICAL_WORKSPACE_NOT_CONFIGURED",
            "PRACTICAL_GIT_CREDENTIAL_REJECTED");

    /** RFC 7240 request header name. */
    private static final String PREFER_HEADER = "Prefer";

    /** Prefer token asking Tema 05 to answer at once. */
    private static final String PREFER_RESPOND_ASYNC = "respond-async";

    /** Header echoing the applied preference (logged only). */
    private static final String PREFERENCE_APPLIED = "Preference-Applied";

    /** Creation status of an attempt whose timer already runs. */
    private static final String STATUS_STARTED = "STARTED";

    /** Creation status of an attempt whose workspace is still being prepared. */
    private static final String STATUS_PROVISIONING = "PROVISIONING";

    /** Shared Gateway HTTP client with the platform's configured timeouts. */
    private final RestClient gatewayRestClient;

    /** Obtains a token scoped to Tema 05. */
    private final GatewayServiceTokenProvider tokenProvider;

    /** Route and service credentials for Tema 05. */
    private final PracticalChallengeGatewayProperties properties;

    /** Creates the practical challenge Gateway adapter.
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param gatewayProperties Tema 05 route and service credentials
     */
    public GatewayPracticalAttemptProvisioningClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            PracticalChallengeGatewayProperties gatewayProperties) {
        this.gatewayRestClient = client;
        this.tokenProvider = provider;
        this.properties = gatewayProperties;
    }

    /** {@inheritDoc} */
    @Override
    public PracticalAttemptCreationResponse create(PracticalAttemptCreationRequest request, boolean respondAsync) {
        return create(request, respondAsync, null);
    }

    /** {@inheritDoc} */
    @Override
    public PracticalAttemptCreationResponse create(
            PracticalAttemptCreationRequest request, boolean respondAsync, UUID organizationId) {
        if (!StringUtils.hasText(properties.attemptCreationPath())) {
            throw unavailable("The practical attempt creation route is not configured", null);
        }
        try {
            String token = organizationId == null ? tokenProvider.tokenFor(properties.serviceId(), properties.scope())
                    : tokenProvider.tokenFor(properties.serviceId(), properties.scope(), organizationId);
            RestClient.RequestBodySpec call = gatewayRestClient.post()
                    .uri(properties.attemptCreationPath())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            if (respondAsync) {
                call = call.header(PREFER_HEADER, PREFER_RESPOND_ASYNC);
            }
            ResponseEntity<PracticalAttemptCreationResponse> response = call
                    .body(request)
                    .retrieve()
                    .toEntity(PracticalAttemptCreationResponse.class);
            LOGGER.debug("Tema 05 creation answered status={} preferenceApplied={}",
                    response.getStatusCode().value(), response.getHeaders().getFirst(PREFERENCE_APPLIED));
            return validateResponse(response, request, respondAsync);
        } catch (ResourceAccessException exception) {
            throw unavailable("The result of practical attempt provisioning is unknown; verify it before retrying",
                    exception);
        } catch (RestClientResponseException exception) {
            throw mapResponseError(exception);
        } catch (ServiceTokenUnavailableException exception) {
            throw unavailable("A service token for Tema 05 is unavailable", exception);
        } catch (RestClientException exception) {
            throw unavailable("Tema 05 could not be reached for practical attempt provisioning", exception);
        }
    }

    private PracticalAttemptProvisioningException mapResponseError(RestClientResponseException exception) {
        HttpStatusCode status = exception.getStatusCode();
        // A validated contract problem is the definitive answer even on a 409, so it is
        // parsed first: the generic conflict stays only for conflicts without one, where
        // the owner of the identity is genuinely unknown and the outcome is ambiguous.
        PracticalAttemptProvisioningException problem = structuredProblem(exception);
        if (problem != null) {
            return problem;
        }
        if (status == HttpStatus.CONFLICT) {
            return new PracticalAttemptProvisioningException(
                    "PRACTICAL_ATTEMPT_CONFLICT",
                    HttpStatus.CONFLICT,
                    "Tema 05 reports that this attempt already exists; verify its owner and workspace before retrying",
                    exception);
        }
        if (isPermanentRejection(status)) {
            LOGGER.warn("PRACTICAL_ATTEMPT_REJECTED upstreamStatus={} upstreamBody={}",
                    status.value(), abbreviated(exception.getResponseBodyAsString()));
            return new PracticalAttemptProvisioningException(
                    "PRACTICAL_ATTEMPT_REJECTED",
                    HttpStatus.BAD_GATEWAY,
                    "Tema 05 rejected the practical attempt request (HTTP " + status.value() + ")",
                    exception);
        }
        return unavailable("Tema 05 could not complete practical attempt provisioning", exception);
    }

    private PracticalAttemptProvisioningException structuredProblem(RestClientResponseException exception) {
        ProblemDetail problem = PracticalProblemParser.parse(exception);
        if (problem == null) {
            return null;
        }
        String retryAfter = exception.getResponseHeaders() == null
                ? null : exception.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER);
        LOGGER.warn("PRACTICAL_ATTEMPT_PROBLEM upstreamStatus={} upstreamCode={}",
                problem.getStatus(), problem.getProperties().get(CODE));
        return new PracticalAttemptProblemException(internalStatus(problem), problem, retryAfter, exception);
    }

    private static HttpStatus internalStatus(ProblemDetail problem) {
        int publicStatus = problem.getStatus();
        if (publicStatus == HttpStatus.SERVICE_UNAVAILABLE.value()
                && PERMANENT_UNAVAILABLE_CODES.contains(problem.getProperties().get(CODE))) {
            return HttpStatus.BAD_GATEWAY;
        }
        return publicStatus == HttpStatus.SERVICE_UNAVAILABLE.value()
                || publicStatus == HttpStatus.TOO_MANY_REQUESTS.value()
                || publicStatus == HttpStatus.BAD_GATEWAY.value()
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY;
    }

    private static boolean isPermanentRejection(HttpStatusCode status) {
        int code = status.value();
        return status.is4xxClientError()
                && code != HttpStatus.UNAUTHORIZED.value()
                && code != HttpStatus.FORBIDDEN.value()
                && code != HttpStatus.REQUEST_TIMEOUT.value()
                && code != HttpStatus.TOO_MANY_REQUESTS.value();
    }

    private static String abbreviated(String body) {
        if (!StringUtils.hasText(body)) {
            return "<empty>";
        }
        String singleLine = body.replaceAll("\\R", " ");
        return singleLine.length() > MAX_LOGGED_BODY ? singleLine.substring(0, MAX_LOGGED_BODY) : singleLine;
    }

    private PracticalAttemptCreationResponse validateResponse(
            ResponseEntity<PracticalAttemptCreationResponse> response,
            PracticalAttemptCreationRequest request,
            boolean respondAsync) {
        if ((response.getStatusCode() != HttpStatus.CREATED && response.getStatusCode() != HttpStatus.OK)
                || response.getBody() == null
                || !request.attemptId().equals(response.getBody().attemptId())
                || !request.practicalChallengeId().equals(response.getBody().practicalChallengeId())
                || request.courseId() == null
                || !acceptedStatus(response.getBody().status(), respondAsync)
                || (response.getBody().requestedCourseId() != null
                        && !request.courseId().equals(response.getBody().requestedCourseId()))) {
            throw new PracticalAttemptProvisioningException(
                    "PRACTICAL_ATTEMPT_INVALID_RESPONSE",
                    HttpStatus.BAD_GATEWAY,
                    "Tema 05 returned an invalid or non-started attempt response");
        }
        return response.getBody();
    }

    /** The async opening accepts an answer whose workspace is still being prepared.
     * @param status creation status reported by Tema 05
     * @param respondAsync whether the request carried {@code Prefer: respond-async}
     * @return whether the engine accepts this creation answer
     */
    private static boolean acceptedStatus(String status, boolean respondAsync) {
        return STATUS_STARTED.equals(status) || (respondAsync && STATUS_PROVISIONING.equals(status));
    }

    private PracticalAttemptProvisioningException unavailable(String detail, Throwable cause) {
        return cause == null
                ? new PracticalAttemptProvisioningException(
                        "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, detail)
                : new PracticalAttemptProvisioningException(
                        "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, detail, cause);
    }
}
