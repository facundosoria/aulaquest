package ar.edu.utn.frc.tup.p4.shared.integration.practical.client;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptProvisioningStatusResponse;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Confirms practical workspaces through the platform Gateway. */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class GatewayPracticalAttemptStatusClient implements PracticalAttemptStatusClient {

    /** Contract code of a deadline rejection. */
    private static final String ACTIVATION_DEADLINE_PASSED = "ACTIVATION_DEADLINE_PASSED";
    /** Contract code of a peer-owned abort. */
    private static final String ATTEMPT_ABORTED = "ATTEMPT_ABORTED";
    /** Contract code of an already applied activation. */
    private static final String ALREADY_ACTIVATED = "ALREADY_ACTIVATED";

    /** Maximum size of a problem body accepted from Tema 05. */
    private static final int MAX_PROBLEM_BODY = 16_384;

    /** Minimal parser for the retryable/problem-code extensions of a 409 answer. */
    private static final ObjectMapper PROBLEM_MAPPER = new ObjectMapper();

    /** Shared Gateway HTTP client with the platform's configured timeouts. */
    private final RestClient gatewayRestClient;

    /** Gateway client with short timeouts, used only for non-blocking provisioning reads. */
    private final RestClient asyncProvisioningRestClient;

    /** Obtains a token scoped to Tema 05. */
    private final GatewayServiceTokenProvider tokenProvider;

    /** Route and service credentials for Tema 05. */
    private final PracticalChallengeGatewayProperties properties;

    /**
     * Creates the practical attempt status adapter.
     *
     * @param client shared Gateway HTTP client used for blocking verification
     * @param asyncClient Gateway HTTP client with provisioning read timeouts
     * @param provider service-token provider
     * @param gatewayProperties Tema 05 route and service credentials
     */
    @Autowired
    public GatewayPracticalAttemptStatusClient(
            @Qualifier("gatewayRestClient") RestClient client,
            @Qualifier("asyncProvisioningRestClient") RestClient asyncClient,
            GatewayServiceTokenProvider provider,
            PracticalChallengeGatewayProperties gatewayProperties) {
        this.gatewayRestClient = client;
        this.asyncProvisioningRestClient = asyncClient;
        this.tokenProvider = provider;
        this.properties = gatewayProperties;
    }

    /**
     * Backward-compatible constructor that uses one client for verification and status reads.
     *
     * @param client Gateway HTTP client
     * @param provider service-token provider
     * @param gatewayProperties Tema 05 route and service credentials
     */
    public GatewayPracticalAttemptStatusClient(
            RestClient client,
            GatewayServiceTokenProvider provider,
            PracticalChallengeGatewayProperties gatewayProperties) {
        this(client, client, provider, gatewayProperties);
    }

    /** {@inheritDoc} */
    @Override
    public void verify(PracticalAttemptCreationRequest request) {
        verify(request, null);
    }

    @Override
    public void verify(PracticalAttemptCreationRequest request, UUID organizationId) {
        PracticalAttemptProvisioningStatusResponse status = fetch(request, gatewayRestClient, organizationId);
        if (!matchesIdentity(request, status)) {
            throw invalid("Tema 05 returned a workspace for a different attempt or academic context");
        }
        verifyConfirmed(status);
        // ponytail: Tema 05's status lacks the challenge ID.
        // Verify it if the contract exposes it.
    }

    /** {@inheritDoc} */
    @Override
    public PracticalWorkspaceStatus read(PracticalAttemptCreationRequest request) {
        return read(request, null);
    }

    @Override
    public PracticalWorkspaceStatus read(PracticalAttemptCreationRequest request, UUID organizationId) {
        PracticalAttemptProvisioningStatusResponse status = fetch(request, asyncProvisioningRestClient, organizationId);
        if (!matchesIdentity(request, status)) {
            throw invalid("Tema 05 returned a workspace for a different attempt or academic context");
        }
        return resolveWorkspaceStatus(status);
    }

    private PracticalAttemptProvisioningStatusResponse fetch(
            PracticalAttemptCreationRequest request, RestClient client, UUID organizationId) {
        if (!StringUtils.hasText(properties.attemptProvisioningStatusPath())) {
            throw unavailable("The practical attempt status route is not configured", null);
        }
        try {
            String token = organizationId == null ? tokenProvider.tokenFor(properties.serviceId(), properties.scope())
                    : tokenProvider.tokenFor(properties.serviceId(), properties.scope(), organizationId);
            return client.get()
                    .uri(properties.attemptProvisioningStatusPath(), request.attemptId())
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .retrieve()
                    .body(PracticalAttemptProvisioningStatusResponse.class);
        } catch (ServiceTokenUnavailableException exception) {
            throw unavailable("A service token for Tema 05 is unavailable", exception);
        } catch (RestClientException exception) {
            throw unavailable("The practical workspace could not be confirmed; retry the same attempt later",
                    exception);
        }
    }

    /** Confirms the attempt from Tema 05's own provisioning state machine.
     * A response carrying {@code status} is authoritative: READY confirms the attempt
     * whether it provisions a repository or grades inline in the browser, and FAILED is
     * a definitive failure instead of a retry. Responses without {@code status} come
     * from Practical releases predating the state machine and keep the legacy
     * workspace-flag plus repository-URL check.
     * @param status fetched provisioning status
     */
    private void verifyConfirmed(PracticalAttemptProvisioningStatusResponse status) {
        if (status.status() == null) {
            if (!status.workspaceReady() || !StringUtils.hasText(status.repositoryUrl())) {
                throw unavailable("The practical workspace has not been confirmed yet", null);
            }
            return;
        }
        if (status.technicalAbortedAt() != null || "ABORTED".equals(status.activationState())) {
            throw failed(status.technicalAbortReason() == null ? "PRACTICAL_TECHNICAL_ABORT"
                    : status.technicalAbortReason());
        }
        switch (parseState(status.status())) {
            case READY:
                return;
            case FAILED:
                throw failed(status.failureCode());
            default:
                throw unavailable("The practical workspace has not been confirmed yet", null);
        }
    }

    private boolean matchesIdentity(
            PracticalAttemptCreationRequest request, PracticalAttemptProvisioningStatusResponse status) {
        return status != null
                && request.courseId() != null
                && request.attemptId().equals(status.attemptId())
                && request.studentId().equals(status.studentId())
                && request.courseId().equals(status.requestedCourseId());
    }

    private PracticalWorkspaceStatus resolveWorkspaceStatus(PracticalAttemptProvisioningStatusResponse status) {
        boolean legacyReady = status.workspaceReady() && StringUtils.hasText(status.repositoryUrl());
        PracticalWorkspaceStatus.State state = status.status() == null
                ? (legacyReady ? PracticalWorkspaceStatus.State.READY
                        : PracticalWorkspaceStatus.State.PROVISIONING)
                : parseState(status.status());
        return new PracticalWorkspaceStatus(state, status.failureCode(),
                status.activationRequired(), status.activationSupported(),
                status.desktopRequired(), status.desktopConnected(), status.desktopSessionId(),
                status.workspaceReadyAt(), status.technicalDeadlineAt(), status.absoluteDeadlineAt(),
                status.activatedAt(), status.activationDeadline(), status.activationKey(),
                status.technicalAbortedAt(), status.technicalAbortReason(), status.activationState(),
                status.cleanupState(), status.cleanupReason());
    }

    @Override
    public PracticalAttemptActivationResponse activate(
            PracticalAttemptActivationRequest request, UUID organizationId) {
        if (!StringUtils.hasText(properties.attemptActivationPath())) {
            throw unavailable("The practical activation route is not configured", null);
        }
        try {
            String token = organizationId == null
                    ? tokenProvider.tokenFor(properties.serviceId(), properties.scope())
                    : tokenProvider.tokenFor(properties.serviceId(), properties.scope(), organizationId);
            PracticalAttemptActivationResponse response = gatewayRestClient.post()
                    .uri(properties.attemptActivationPath(), request.attemptId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(request)
                    .retrieve()
                    .body(PracticalAttemptActivationResponse.class);
            return validateActivation(request, response);
        } catch (RestClientResponseException exception) {
            throw mapActivationFailure(exception);
        } catch (ServiceTokenUnavailableException exception) {
            throw unavailable("A service token for Tema 05 is unavailable", exception);
        } catch (RestClientException exception) {
            throw unavailable("The practical activation outcome is unknown; verify it before retrying", exception);
        }
    }

    @Override
    public PracticalAttemptAbortResponse abort(PracticalAttemptAbortRequest request, UUID organizationId) {
        if (!StringUtils.hasText(properties.attemptAbortPath())) {
            throw unavailable("The practical abort route is not configured", null);
        }
        try {
            String token = organizationId == null
                    ? tokenProvider.tokenFor(properties.serviceId(), properties.scope())
                    : tokenProvider.tokenFor(properties.serviceId(), properties.scope(), organizationId);
            PracticalAttemptAbortResponse response = gatewayRestClient.post()
                    .uri(properties.attemptAbortPath(), request.attemptId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .body(request)
                    .retrieve()
                    .body(PracticalAttemptAbortResponse.class);
            if (response == null || !request.attemptId().equals(response.attemptId())
                    || !"ABORTED".equals(response.status())
                    || !request.abortKey().equals(response.abortKey())) {
                throw new PracticalAttemptProvisioningException(
                        "PRACTICAL_ABORT_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY,
                        "Tema 05 returned an invalid technical abort answer");
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw abortUnavailable(exception);
        } catch (ServiceTokenUnavailableException exception) {
            throw unavailable("A service token for Tema 05 is unavailable", exception);
        } catch (RestClientException exception) {
            throw unavailable("The practical abort outcome is unknown; retry it", exception);
        }
    }

    private PracticalAttemptActivationResponse validateActivation(
            PracticalAttemptActivationRequest request, PracticalAttemptActivationResponse response) {
        if (response == null || !request.attemptId().equals(response.attemptId())
                || !request.activationKey().equals(response.activationKey())
                || !"ACTIVATED".equals(response.status())
                || !response.dataPlaneAllowed()
                || response.startedAt() == null
                || response.activatedAt() == null
                || !response.startedAt().equals(request.startedAt())
                || !Objects.equals(response.deadline(), request.deadline())
                || (request.desktopSessionId() != null && response.desktopSessionId() != null
                        && !request.desktopSessionId().equals(response.desktopSessionId()))) {
            throw new PracticalAttemptProvisioningException(
                    "PRACTICAL_ACTIVATION_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY,
                    "Tema 05 returned an activation that does not match this attempt");
        }
        return response;
    }

    private PracticalAttemptProvisioningException mapActivationFailure(RestClientResponseException exception) {
        if (exception.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
            String code = problemMember(exception, "code");
            boolean retryable = problemRetryable(exception) || isRetryableActivationCode(code);
            if (retryable) {
                return new PracticalAttemptProvisioningException(
                        "PRACTICAL_ACTIVATION_PENDING", HttpStatus.SERVICE_UNAVAILABLE,
                        "Tema 05 is not ready to activate this attempt yet", exception, false);
            }
            return new PracticalAttemptProvisioningException(
                    terminalActivationCode(code), HttpStatus.CONFLICT,
                    "Tema 05 refuses the activation of this attempt", exception, true);
        }
        return unavailable("The practical activation could not be applied; retry the same attempt", exception);
    }

    private PracticalAttemptProvisioningException abortUnavailable(RestClientResponseException exception) {
        if (exception.getStatusCode().value() == HttpStatus.CONFLICT.value()
                && ALREADY_ACTIVATED.equals(problemMember(exception, "code"))) {
            return new PracticalAttemptProvisioningException(
                    "PRACTICAL_ALREADY_ACTIVATED", HttpStatus.CONFLICT,
                    "Tema 05 reports the attempt already activated; reconcile instead of aborting",
                    exception, false);
        }
        return new PracticalAttemptProvisioningException(
                "PRACTICAL_ABORT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE,
                "The practical technical abort could not be confirmed; retry it", exception);
    }

    private static String terminalActivationCode(String code) {
        if (ACTIVATION_DEADLINE_PASSED.equals(code)) {
            return "PRACTICAL_ACTIVATION_DEADLINE_PASSED";
        }
        if (ATTEMPT_ABORTED.equals(code)) {
            return "PRACTICAL_ATTEMPT_ABORTED";
        }
        if (ALREADY_ACTIVATED.equals(code)) {
            return "PRACTICAL_ALREADY_ACTIVATED";
        }
        return "PRACTICAL_ACTIVATION_CONFLICT";
    }

    private static boolean isRetryableActivationCode(String code) {
        return "ATTEMPT_NOT_READY".equals(code)
                || "DESKTOP_NOT_CONNECTED".equals(code)
                || "DESKTOP_SESSION_CHANGED".equals(code);
    }

    private static boolean problemRetryable(RestClientResponseException exception) {
        JsonNode problem = problemNode(exception);
        return problem != null && problem.path("retryable").asBoolean(false);
    }

    private static String problemMember(RestClientResponseException exception, String member) {
        JsonNode problem = problemNode(exception);
        JsonNode value = problem == null ? null : problem.get(member);
        return value == null || value.isNull() ? null : value.asText();
    }

    private static JsonNode problemNode(RestClientResponseException exception) {
        String body = exception.getResponseBodyAsString();
        if (!StringUtils.hasText(body) || body.length() > MAX_PROBLEM_BODY) {
            return null;
        }
        try {
            return PROBLEM_MAPPER.readTree(body);
        } catch (JacksonException invalid) {
            return null;
        }
    }

    private PracticalWorkspaceStatus.State parseState(String value) {
        switch (value.trim()) {
            case "PROVISIONING":
                return PracticalWorkspaceStatus.State.PROVISIONING;
            case "READY":
                return PracticalWorkspaceStatus.State.READY;
            case "FAILED":
                return PracticalWorkspaceStatus.State.FAILED;
            default:
                throw invalid("Tema 05 returned an unknown provisioning status");
        }
    }

    /** Reports Tema 05's definitive provisioning failure.
     * FAILED is terminal in the remote state machine, so retrying the same attempt
     * cannot succeed: the attempt is closed and the answer directs the student to a
     * new one. The 503 is the contract status of a cancelled workspace
     * ({@code ENGINE_PRACTICAL_WORKSPACE_FAILED} in attempt-opening.yaml), the same
     * one the asynchronous path answers, so the same code never reports two statuses.
     * @param failureCode remote reason code, or null when Tema 05 reported none
     * @return definitive provisioning exception that closes the pending attempt
     */
    private PracticalAttemptProvisioningException failed(String failureCode) {
        String detail = failureCode == null
                ? "Tema 05 could not prepare the practical workspace; start a new attempt"
                : "Tema 05 could not prepare the practical workspace (" + failureCode
                        + "); start a new attempt";
        return new PracticalAttemptProvisioningException(
                "PRACTICAL_WORKSPACE_FAILED", HttpStatus.SERVICE_UNAVAILABLE, detail, null, true);
    }

    private PracticalAttemptProvisioningException invalid(String detail) {
        return new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY, detail);
    }

    private PracticalAttemptProvisioningException unavailable(String detail, Throwable cause) {
        return cause == null
                ? new PracticalAttemptProvisioningException(
                        "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, detail)
                : new PracticalAttemptProvisioningException(
                        "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, detail, cause);
    }
}
