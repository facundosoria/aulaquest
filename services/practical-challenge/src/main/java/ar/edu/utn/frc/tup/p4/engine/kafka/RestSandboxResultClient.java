package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.util.UUID;

/**
 * {@link SandboxResultClient} over the gateway: it requests a service token
 * and reads the run with it, like every micro-to-micro call of the platform.
 * Registered only in {@code kafka} mode, the one that consumes the event. Any
 * failure of the call is reported as {@link SandboxResultUnavailableException}
 * so the record is retried; the service token is reused until shortly before it expires; a run the sandbox answers 404 for is reported as
 * its subclass {@link SandboxResultNotFoundException}, which the listener and the sweeper treat as transient.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings("PMD.CommentSize")
public class RestSandboxResultClient implements SandboxResultClient {

    /**
     * Message prefix for result read errors.
     */
    private static final String MSG_RESULT_OF = "The result of ";

    /**
     * Message suffix for result read errors.
     */
    private static final String MSG_COULD_NOT_READ = " could not be read";

    /**
     * Message for empty response from sandbox.
     */
    private static final String MSG_EMPTY_BODY = "The sandbox answered without a body for ";

    /**
     * HTTP client pointed at the gateway.
     */
    private final RestClient http;

    /**
     * Path, audience and scope of the call.
     */
    private final SandboxClientProperties properties;

    /** Shared platform token provider. */
    private final ServiceTokenClient tokens;

    /** Resolves the organization persisted with the completed sandbox run. */
    private final SandboxOrganizationResolver organizations;

    /**
     * Creates the client with its service credentials.
     * @param restClient HTTP client pointed at the gateway
     * @param clientProperties path, audience and scope of the call
     * @param serviceTokenClient shared org-aware service-token provider
     * @param organizationResolver persisted owner lookup for sandbox result reads
     */
    @Autowired
    public RestSandboxResultClient(RestClient restClient, SandboxClientProperties clientProperties,
            ServiceTokenClient serviceTokenClient,
            SandboxOrganizationResolver organizationResolver) {
        this.http = restClient;
        this.properties = clientProperties;
        this.tokens = serviceTokenClient;
        this.organizations = organizationResolver;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SandboxExecutionResultPayload fetchResult(String executionId, String correlationId) {
        return parse(executionId, read(executionId, correlationId, properties.getResultPath()),
                SandboxExecutionResultPayload.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SandboxNormalizedResultPayload fetchNormalizedResult(String executionId, String correlationId) {
        return parse(executionId, read(executionId, correlationId, properties.getResultPathV2()),
                SandboxNormalizedResultPayload.class);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public SandboxGradingJobPayload fetchGradingJobResult(String executionId, String correlationId) {
        return parse(executionId, read(executionId, correlationId, properties.getResultPath()),
                SandboxGradingJobPayload.class);
    }

    private byte[] read(String executionId, String correlationId, String path) {
        try {
            UUID organizationId = organizationOf(executionId, correlationId);
            return http.get()
                    .uri(uriBuilder -> uriBuilder.path(path)
                            .queryParam("organization_id", organizationId).build(executionId))
                    .header("Authorization", "Bearer " + tokens.tokenForGatewayPeer(properties.getAudience(),
                            properties.getScope(), organizationId))
                    .exchange((request, response) -> readAnswer(executionId, response, organizationId));
        } catch (RestClientException failure) {
            throw new SandboxResultUnavailableException(MSG_RESULT_OF + executionId + MSG_COULD_NOT_READ, failure);
        }
    }

    /**
     * Uses the execution owner once the handoff is stored, or the durable correlation before that.
     * @param executionId identifier assigned by the sandbox
     * @param correlationId durable owner correlation, or {@code null}
     * @return the organization the read must be scoped to
     */
    private UUID organizationOf(String executionId, String correlationId) {
        if (correlationId == null || correlationId.isBlank()) {
            return organizations.requireExecutionOrganization(executionId);
        }
        return organizations.requireOrganizationFor(correlationId, executionId);
    }

    /**
     * Turns the HTTP answer into the bytes of its body. The body is read with a limit, so a
     * hostile or broken sandbox cannot make the consumer hold an unbounded answer in memory.
     * @param executionId the run being read
     * @param response the answer of the gateway
     * @param organizationId owner of the persisted sandbox resource
     * @return the bytes of the body
     * @throws IOException if the body cannot be read
     */
    private byte[] readAnswer(String executionId, RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response,
            UUID organizationId) throws IOException {
        int code = response.getStatusCode().value();
        if (code == HttpStatus.NOT_FOUND.value()) {
            throw new SandboxResultNotFoundException("The sandbox does not know the run " + executionId, null);
        }
        if (code == HttpStatus.UNAUTHORIZED.value()) {
            tokens.invalidate(properties.getAudience(), properties.getScope(), organizationId);
            throw new SandboxResultUnavailableException("The token was rejected reading " + executionId);
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new SandboxResultUnavailableException("The sandbox answered " + code + " for " + executionId);
        }
        int limit = properties.getMaxResponseBytes();
        byte[] raw = response.getBody().readNBytes(limit + 1);
        if (raw.length > limit) {
            throw new InvalidSandboxResultException(MSG_RESULT_OF + executionId + " is larger than " + limit
                    + " bytes");
        }
        return raw;
    }

    private <T> T parse(String executionId, byte[] raw, Class<T> type) {
        if (raw.length == 0) {
            throw new SandboxResultUnavailableException(MSG_EMPTY_BODY + executionId);
        }
        try {
            T body = SandboxPayloadJson.MAPPER.readValue(raw, type);
            if (body == null) {
                throw new SandboxResultUnavailableException(MSG_EMPTY_BODY + executionId);
            }
            return body;
        } catch (JacksonException unreadable) {
            throw new SandboxResultUnavailableException(MSG_RESULT_OF + executionId + MSG_COULD_NOT_READ,
                    unreadable);
        }
    }

}
