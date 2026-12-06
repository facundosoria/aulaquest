package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

import ar.edu.utn.frc.tup.p4.authoring.application.AuthoringWireJson;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringLlmProperties;
import ar.edu.utn.frc.tup.p4.config.CohortOrganizationResolver;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * M2M client of the durable LLM authoring API, always through the Gateway.
 * The token is bound to the persisted teacher and every call carries the
 * persisted challenge organization. Peer answers map to retryable,
 * permanent or expired failures.
 */
@Component
public class AuthoringLlmClient {

    /** Correlation header of the platform. */
    private static final String REQUEST_ID_HEADER = "X-Request-Id";

    /** W3C trace context header. */
    private static final String TRACE_PARENT_HEADER = "traceparent";

    /** Idempotency header. */
    private static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    /** Gateway client. */
    private final RestClient http;

    /** Existing client-credentials tokens. */
    private final ServiceTokenClient tokens;

    /** M2M configuration. */
    private final AuthoringLlmProperties properties;

    /** Persisted owner of the challenge, the only source of the tenant selector. */
    private final PersistedOrganizationLookup organizations;

    /**
     * Creates the client.
     * @param gatewayRestClient Gateway client
     * @param tokenClient service token client
     * @param llmProperties M2M configuration
     * @param organizationLookup persisted owner of the challenge
     */
    public AuthoringLlmClient(@Qualifier("gatewayRestClient") RestClient gatewayRestClient,
            ServiceTokenClient tokenClient, AuthoringLlmProperties llmProperties,
            PersistedOrganizationLookup organizationLookup) {
        this.http = gatewayRestClient;
        this.tokens = tokenClient;
        this.properties = llmProperties;
        this.organizations = organizationLookup;
    }

    /**
     * Creates the durable request, or replays it with the same idempotency key.
     * @param operation the persisted operation
     * @return the accepted request
     */
    public LlmRequestResponse submit(AuthoringOperationEntity operation) {
        LlmChangeSetRequest request = new LlmChangeSetRequest(operation.getChallengeId(),
                operation.getBaseRevision(), operation.getSnapshotSha256(), operation.getInstruction(),
                AuthoringWireJson.readManifest(operation.getSnapshot()));
        return call(RequestKind.SUBMIT, operation, (token, organizationId) -> http.post()
                .uri(CohortOrganizationResolver.withOrganization(collectionPath(operation.getCourseCohortId()),
                        organizationId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(REQUEST_ID_HEADER, operation.getRequestId())
                .header(TRACE_PARENT_HEADER, operation.getTraceparent())
                .header(IDEMPOTENCY_KEY_HEADER, operation.getIdempotencyKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .body(LlmRequestResponse.class));
    }

    /**
     * Reads the safe status of the durable LLM request.
     * @param operation the persisted operation
     * @return the remote status
     */
    public LlmStatusResponse status(AuthoringOperationEntity operation) {
        String requestId = requireRemoteId(operation);
        return call(RequestKind.STATUS, operation, (token, organizationId) -> http.get()
                .uri(CohortOrganizationResolver.withOrganization(
                        collectionPath(operation.getCourseCohortId()) + "/" + encode(requestId), organizationId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(REQUEST_ID_HEADER, operation.getRequestId())
                .header(TRACE_PARENT_HEADER, operation.getTraceparent())
                .header(IDEMPOTENCY_KEY_HEADER, operation.getIdempotencyKey())
                .retrieve()
                .body(LlmStatusResponse.class));
    }

    /**
     * Reads the validated change set of a ready durable request.
     * @param operation the persisted operation
     * @return the raw schema v1 JSON
     */
    public String changeSet(AuthoringOperationEntity operation) {
        String requestId = requireRemoteId(operation);
        return call(RequestKind.CHANGE_SET, operation, (token, organizationId) -> http.get()
                .uri(CohortOrganizationResolver.withOrganization(
                        collectionPath(operation.getCourseCohortId()) + "/" + encode(requestId) + "/change-set",
                        organizationId))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(REQUEST_ID_HEADER, operation.getRequestId())
                .header(TRACE_PARENT_HEADER, operation.getTraceparent())
                .header(IDEMPOTENCY_KEY_HEADER, operation.getIdempotencyKey())
                .retrieve()
                .body(String.class));
    }

    private <T> T call(RequestKind kind, AuthoringOperationEntity operation,
            BiFunction<String, UUID, T> call) {
        UUID teacher = teacherOf(operation);
        UUID organizationId = organizationOf(operation);
        try {
            return call.apply(tokens.token(properties.getAudience(), properties.getScope(), teacher, organizationId),
                    organizationId);
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            tokens.invalidate(properties.getAudience(), properties.getScope(), teacher, organizationId);
            try {
                return call.apply(tokens.token(properties.getAudience(), properties.getScope(), teacher, organizationId),
                    organizationId);
            } catch (RestClientResponseException failure) {
                throw preserve(map(failure, kind), unauthorized);
            } catch (RestClientException failure) {
                throw preserve(transientFailure(failure), unauthorized);
            }
        } catch (RestClientResponseException failure) {
            throw map(failure, kind);
        } catch (RestClientException failure) {
            throw transientFailure(failure);
        }
    }

    private UUID organizationOf(AuthoringOperationEntity operation) {
        return organizations.ofChallenge(operation.getChallengeId()).orElseThrow(
                () -> new AuthoringLlmContractException("The challenge has no persisted organization"));
    }

    private static UUID teacherOf(AuthoringOperationEntity operation) {
        try {
            return UUID.fromString(operation.getTeacherId());
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new AuthoringLlmContractException("The operation teacher is not a valid delegated identity",
                    invalid);
        }
    }

    private static RuntimeException preserve(RuntimeException failure, Throwable original) {
        failure.addSuppressed(original);
        return failure;
    }

    private RuntimeException map(RestClientResponseException failure, RequestKind kind) {
        int status = failure.getStatusCode().value();
        if (status == HttpStatus.REQUEST_TIMEOUT.value() || status == HttpStatus.TOO_MANY_REQUESTS.value()
                || failure.getStatusCode().is5xxServerError()) {
            return new AuthoringLlmTransientException("The LLM service is temporarily unavailable",
                    retryAfter(failure.getResponseHeaders()), failure);
        }
        if (status == HttpStatus.GONE.value()) {
            return new AuthoringLlmExpiredException("The LLM request expired");
        }
        if (status == HttpStatus.CONFLICT.value() && kind == RequestKind.CHANGE_SET
                && isNotReady(failure)) {
            return new AuthoringLlmTransientException("The LLM change set is not ready yet", null, failure);
        }
        return new AuthoringLlmContractException("The LLM service rejected the authoring request", failure);
    }

    private static boolean isNotReady(RestClientResponseException failure) {
        String body = failure.getResponseBodyAsString();
        return body != null && body.contains("authoring_not_ready");
    }

    private static AuthoringLlmTransientException transientFailure(RestClientException failure) {
        return new AuthoringLlmTransientException("The LLM service could not be reached", null, failure);
    }

    private static Duration retryAfter(HttpHeaders headers) {
        String value = headers == null ? null : headers.getFirst(HttpHeaders.RETRY_AFTER);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Duration.ofSeconds(Long.parseLong(value.trim()));
        } catch (NumberFormatException invalid) {
            try {
                return Duration.between(Instant.now(), ZonedDateTime.parse(value.trim(),
                        DateTimeFormatter.RFC_1123_DATE_TIME).toInstant());
            } catch (DateTimeParseException unparseable) {
                return null;
            }
        }
    }

    private String collectionPath(String courseCohortId) {
        return properties.getRequestsPath().replace("{course_cohort_id}", encode(courseCohortId));
    }

    private static String encode(String value) {
        return UriUtils.encodePathSegment(value, StandardCharsets.UTF_8);
    }

    private static String requireRemoteId(AuthoringOperationEntity operation) {
        String requestId = operation.getRemoteRequestId();
        if (requestId == null || requestId.isBlank()) {
            throw new AuthoringLlmContractException("The operation has no durable LLM request id");
        }
        return requestId;
    }

    /** Request kind, for the context-specific 409 classification. */
    private enum RequestKind {
        /** Durable request creation. */
        SUBMIT,
        /** Remote status read. */
        STATUS,
        /** Change set read. */
        CHANGE_SET
    }
}
