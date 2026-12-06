package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.sandbox.ComponentStack;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxDispatchStatus;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionResult;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxIdempotencyConflictException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRegradeClient;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@link SandboxExecutionClient} over the gateway: it requests a service
 * token and dispatches the execution by reference (the student's repository
 * and the pinned tests) with it, like every micro-to-micro call of the platform. Registered only in
 * {@code kafka} mode, the one whose result arrives through the event bus;
 * outside it, {@code StubSandboxExecutionClient} is the one registered, so
 * exactly one {@link SandboxExecutionClient} bean exists per mode. Its own
 * service token is cached independently of {@link RestSandboxResultClient}'s,
 * since the two are asked with a different scope. Any failure of the call
 * (network, a non-2xx answer, a body that cannot be understood, or a
 * rejected token) is reported as {@link SandboxUnavailableException}, which
 * {@code HttpSandboxDispatcher} already treats as "the correction stays
 * partial": the caller never gets a plain {@link RestClientException}.
 */
@Component
@ConditionalOnProperty(prefix = "app.engine.sandbox", name = "mode", havingValue = "kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"}) // Submit and regrade share one REST client and its config.
public class RestSandboxExecutionClient implements SandboxExecutionClient, SandboxRegradeClient {

    /**
     * Reads the body of the {@code 202}. Unknown fields are ignored.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Problem code of the sandbox's answer when it rejects a bundle.
     */
    private static final Pattern PROBLEM_CODE = Pattern.compile("\"code\"\\s*:\\s*\"([^\"]+)\"");

    /**
     * Problem code of the {@code 409} the sandbox answers to a known key sent with different content.
     */
    private static final String IDEMPOTENCY_CONFLICT = "SANDBOX_IDEMPOTENCY_CONFLICT";

    /**
     * HTTP client pointed at the gateway.
     */
    private final RestClient http;

    /**
     * Path and write scope of the call.
     */
    private final SandboxClientProperties properties;

    /** Shared platform token provider. */
    private final ServiceTokenClient tokens;

    /** Resolves the organization persisted with the attempt being dispatched. */
    private final SandboxOrganizationResolver organizations;

    /**
     * Creates the client with its service credentials.
     * @param restClient HTTP client pointed at the gateway
     * @param clientProperties path and write scope of the call
     * @param serviceTokenClient shared org-aware service-token provider
     * @param organizationResolver persisted owner lookup for dispatch and regrade requests
     */
    @Autowired
    public RestSandboxExecutionClient(RestClient restClient, SandboxClientProperties clientProperties,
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
    public SandboxExecutionResult submitExecution(SandboxExecutionRequest request) {
        try {
            UUID organizationId = organizations.requireOrganization(request.getAttemptId());
            byte[] raw = http.post()
                    .uri(uriBuilder -> uriBuilder.path(properties.getSubmitPath())
                            .queryParam("organization_id", organizationId).build())
                    .header("Authorization", "Bearer " + tokens.tokenForGatewayPeer(properties.getAudience(),
                            properties.getSubmitScope(), organizationId))
                    .header("Idempotency-Key", request.getIdempotencyKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(bodyOf(request))
                    .exchange((req, response) -> readAnswer(response, organizationId));
            return parse(raw);
        } catch (RestClientException failure) {
            throw new SandboxUnavailableException(
                    "The execution of " + request.getAttemptId() + " could not be dispatched", failure);
        }
    }

    /**
     * {@inheritDoc}
     * Uses the same service token as the dispatch. A {@code 2xx} (including the replay of a known key)
     * is success; {@code 401}, {@code 429} and {@code 5xx} are retryable; any other {@code 4xx} is a refusal.
     */
    @Override
    public void regrade(String sandboxExecutionId, String idempotencyKey) {
        try {
            UUID organizationId = organizations.requireExecutionOrganization(sandboxExecutionId);
            http.post()
                    .uri(uriBuilder -> uriBuilder.path(properties.getRegradePath())
                            .queryParam("organization_id", organizationId).build(sandboxExecutionId))
                    .header("Authorization", "Bearer " + tokens.tokenForGatewayPeer(properties.getAudience(),
                            properties.getSubmitScope(), organizationId))
                    .header("Idempotency-Key", idempotencyKey)
                    .exchange((req, response) -> {
                        readRegradeAnswer(response, organizationId);
                        return Boolean.TRUE;
                    });
        } catch (RestClientException failure) {
            throw new SandboxUnavailableException(
                    "The regrade of " + sandboxExecutionId + " could not be requested", failure);
        }
    }

    private void readRegradeAnswer(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response,
            UUID organizationId) throws IOException {
        int code = response.getStatusCode().value();
        if (code == HttpStatus.UNAUTHORIZED.value()) {
            invalidateToken(organizationId);
            throw new SandboxUnavailableException("The token was rejected requesting the regrade");
        }
        if (code == HttpStatus.TOO_MANY_REQUESTS.value()) {
            throw new SandboxUnavailableException("The sandbox admission limit requires a later retry");
        }
        if (response.getStatusCode().is4xxClientError()) {
            throw rejectionOf(response, code);
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new SandboxUnavailableException("The sandbox answered " + code + " requesting the regrade");
        }
    }

    /**
     * Turns the HTTP answer into the bytes of its body.
     * @param response the answer of the gateway
     * @param organizationId owner of the persisted sandbox resource
     * @return the bytes of the body
     * @throws IOException if the body cannot be read
     */
    private byte[] readAnswer(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response,
            UUID organizationId) throws IOException {
        int code = response.getStatusCode().value();
        if (code == HttpStatus.UNAUTHORIZED.value()) {
            invalidateToken(organizationId);
            throw new SandboxUnavailableException("The token was rejected dispatching the execution");
        }
        if (code == HttpStatus.TOO_MANY_REQUESTS.value()) {
            throw new SandboxUnavailableException("The sandbox admission limit requires a later retry");
        }
        if (response.getStatusCode().is4xxClientError()) {
            throw rejectionOf(response, code);
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            throw new SandboxUnavailableException("The sandbox answered " + code + " dispatching the execution");
        }
        return response.getBody().readAllBytes();
    }

    /**
     * Evicts the rejected token so the next business retry asks for a fresh one, without re-sending this POST.
     * @param organizationId owner of the dispatched attempt
     */
    private void invalidateToken(UUID organizationId) {
        tokens.invalidate(properties.getAudience(), properties.getSubmitScope(), organizationId);
    }

    /**
     * Builds the exception of a deterministic rejection, described with the problem code of the
     * sandbox's answer, or with its raw body when no code can be read. A {@code 409} with the
     * {@code SANDBOX_IDEMPOTENCY_CONFLICT} code is the idempotency conflict, apart from any other rejection.
     * @param response the rejected answer
     * @param status the HTTP status of the answer
     * @return the exception to throw
     * @throws IOException if the body cannot be read
     */
    private SandboxRejectedException rejectionOf(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response,
            int status)
            throws IOException {
        String body = response.getBody() == null
                ? ""
                : new String(response.getBody().readAllBytes(), StandardCharsets.UTF_8).strip();
        Matcher code = PROBLEM_CODE.matcher(body);
        if (code.find()) {
            String problem = code.group(1);
            String message = "The sandbox rejected the execution (" + problem + ")";
            return status == HttpStatus.CONFLICT.value() && IDEMPOTENCY_CONFLICT.equals(problem)
                    ? new SandboxIdempotencyConflictException(message)
                    : new SandboxRejectedException(message);
        }
        return new SandboxRejectedException(body.isEmpty()
                ? "The sandbox rejected the execution"
                : "The sandbox rejected the execution: " + body);
    }

    private SandboxExecutionResult parse(byte[] raw) {
        if (raw.length == 0) {
            throw new SandboxUnavailableException("The sandbox answered without a body dispatching the execution");
        }
        SubmitAnswer answer;
        try {
            answer = JSON.readValue(raw, SubmitAnswer.class);
        } catch (JacksonException unreadable) {
            throw new SandboxUnavailableException("The sandbox's answer could not be read", unreadable);
        }
        if (answer == null || answer.executionId() == null || answer.executionId().isBlank()) {
            throw new SandboxUnavailableException("The sandbox's answer does not carry an executionId");
        }
        return SandboxExecutionResult.builder()
                .executionId(answer.executionId())
                .status(SandboxDispatchStatus.QUEUED)
                .queuePosition(answer.queuePosition())
                .build();
    }

    private SubmitRequestBody bodyOf(SandboxExecutionRequest request) {
        return new SubmitRequestBody(request.getProfileId(), request.getStudentId(), request.getCourseId(),
                request.getAttemptId(),
                new SourceRef(request.getSourceRepo(), request.getSourceSha()),
                new TestsRef(request.getTestsRepo(), request.getTestsSha(), request.getTestsPath()),
                request.getPublicationId(), request.getPublicationRevision(), stacksOf(request));
    }

    // Null on purpose: an absent member, not an empty list, keeps the body of an attempt without stacks unchanged.
    @SuppressWarnings("PMD.ReturnEmptyCollectionRatherThanNull")
    private static List<StackRef> stacksOf(SandboxExecutionRequest request) {
        List<ComponentStack> stacks = request.getComponentStacks();
        if (stacks == null || stacks.isEmpty()) {
            return null;
        }
        return stacks.stream().map(stack -> new StackRef(stack.componentId(), stack.stackId())).toList();
    }

    /**
     * Body of {@code POST /api/sandbox/executions}, snake_case like the rest of the
     * sandbox's HTTP wire. The execution is described by reference: the sandbox clones
     * the student's repository at {@code source} and the tests at {@code tests}.
     * @param profileId the evaluation profile to run
     * @param studentId the student who owns the attempt
     * @param courseId the course the attempt belongs to
     * @param attemptId the attempt being executed
     * @param source the student's repository at the delivered commit
     * @param tests the challenge's tests at the pinned commit
     * @param publicationId the publication that is graded, omitted for an attempt pinned to none
     * @param publicationRevision the revision of that publication, sent only together with its id
     * @param componentStacks the stack of each component that has one, omitted when none has
     */
    private record SubmitRequestBody(@JsonProperty("profile_id") String profileId,
            @JsonProperty("student_id") String studentId, @JsonProperty("course_id") String courseId,
            @JsonProperty("attempt_id") String attemptId, SourceRef source, TestsRef tests,
            @JsonProperty("publication_id") @JsonInclude(JsonInclude.Include.NON_NULL) String publicationId,
            @JsonProperty("publication_revision") @JsonInclude(JsonInclude.Include.NON_NULL)
            String publicationRevision,
            @JsonProperty("component_stacks") @JsonInclude(JsonInclude.Include.NON_NULL)
            List<StackRef> componentStacks) {
    }

    /**
     * One entry of {@code component_stacks}: the stack a component of the publication runs as.
     * @param componentId the component id in the composition
     * @param stackId the id of the stack of the stack contract
     */
    private record StackRef(@JsonProperty("component_id") String componentId,
            @JsonProperty("stack_id") String stackId) {
    }

    /**
     * The student's repository of {@link SubmitRequestBody}, at the commit that is evaluated.
     * @param repo the {@code owner/name} of the repository
     * @param sha the commit evaluated
     */
    private record SourceRef(String repo, String sha) {
    }

    /**
     * The challenge's tests of {@link SubmitRequestBody}, at the commit pinned by the template save.
     * @param repo the {@code owner/name} of the template repository
     * @param sha the commit of the test branch
     * @param path the path of the tests inside that branch
     */
    private record TestsRef(String repo, String sha, String path) {
    }

    /**
     * Body of the sandbox's {@code 202 Accepted}. Unknown fields (such as
     * {@code status}, always {@code QUEUED} for a {@code 202}) are ignored.
     * @param executionId the id assigned to the execution by the sandbox
     * @param queuePosition the execution's position in the sandbox's queue
     */
    private record SubmitAnswer(@JsonProperty("execution_id") String executionId,
            @JsonProperty("queue_position") Integer queuePosition) {
    }
}
