package ar.edu.utn.frc.tup.p4.shared.integration.practical;

import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptStatusClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptProvisioningStatusResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.error.ServiceTokenUnavailableException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.DateTimeFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract tests for confirming a practical workspace through the Gateway.
 * Validates that attempt provisioning status is queried with the correct service token,
 * ensuring workspace readiness and course correlation before transitioning the attempt to STARTED.
 */
@ExtendWith(MockitoExtension.class)
class GatewayPracticalAttemptStatusClientTest {

    /**
     * Relative route template for practical attempts.
     */
    private static final String PATH = "/api/practical-challenge/attempts";

    /**
     * Relative route template for practical provisioning status checks.
     */
    private static final String STATUS_PATH = PATH + "/{id}/provisioning-status";

    /**
     * Expected audience identifier for Tema 05.
     */
    private static final String SERVICE_ID = "practical-challenge-service";

    /**
     * Expected authorization scope required to check provisioning status.
     */
    private static final String SCOPE = "practical-challenge.ping.read";

    /**
     * Relative route template for practical technical aborts.
     */
    private static final String ABORT_PATH = PATH + "/{id}/abort";

    /**
     * Fixed test attempt identifier.
     */
    private static final UUID ATTEMPT_ID = UUID.randomUUID();

    /**
     * Stable abort identity reused by every retry.
     */
    private static final UUID ABORT_KEY = UUID.randomUUID();

    /**
     * Fixed test challenge identifier.
     */
    private static final UUID CHALLENGE_ID = UUID.randomUUID();

    /**
     * Fixed test student identifier.
     */
    private static final UUID STUDENT_ID = UUID.randomUUID();

    /**
     * Fixed test course identifier.
     */
    private static final UUID COURSE_ID = UUID.randomUUID();

    /** Relative route template for practical activation. */
    private static final String ACTIVATION_PATH = PATH + "/{id}/activate";
    /** Stable activation identity reused by every retry. */
    private static final UUID ACTIVATION_KEY = UUID.randomUUID();
    /** Organization used for organization-scoped tokens. */
    private static final UUID ORGANIZATION_ID = UUID.randomUUID();
    /** Academic start sent in the activation command. */
    private static final Instant STARTED_AT = Instant.parse("2026-11-02T22:00:00Z");
    /** Academic deadline sent in the activation command. */
    private static final Instant DEADLINE = Instant.parse("2026-11-02T23:00:00Z");
    /** Instant the peer applied the activation. */
    private static final Instant ACTIVATED_AT = Instant.parse("2026-11-02T22:00:02Z");
    /** Serializes activation acknowledgements through their wire mapping. */
    private static final JsonMapper WIRE_MAPPER = JsonMapper.builder()
            .disable(DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    /**
     * Mock provider for generating authenticated service tokens.
     */
    @Mock
    private GatewayServiceTokenProvider tokenProvider;

    /**
     * Instance of the status client under test.
     */
    private GatewayPracticalAttemptStatusClient client;

    /**
     * Verifies that a workspace confirmation succeeds when the owner, course, and workspace readiness match,
     * ignoring remote Git commit metadata.
     */
    @Test
    void confirmsTheOwnerCourseAndWorkspaceWithoutInspectingGitCommit() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"versionCommitSha\":\"git-sha-owned-by-t05\""
                + ",\"repository_url\":\"https://github.com/example/workspace\",\"workspace_ready\":true}");

        client.verify(request());

        server.verify();
    }

    /**
     * Verifies that workspace verification accepts responses where the internal course ID differs
     * as long as the requested course ID matches.
     */
    @Test
    void acceptsWorkspaceWhenCourseDiffersFromRequestedCourse() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + UUID.randomUUID()
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"versionCommitSha\":\"a-different-git-sha-is-not-motors-concern\""
                + ",\"repository_url\":\"https://github.com/example/workspace\",\"workspace_ready\":true}");

        client.verify(request());

        server.verify();
    }

    /**
     * Verifies that workspace verification accepts the internal course identifier Tema 05 sends,
     * which is not a UUID, as long as the requested course ID matches.
     */
    @Test
    void acceptsWorkspaceWithNonUuidCourseId() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"1"
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"version_commit_sha\":\"git-sha-owned-by-t05\""
                + ",\"repository_url\":\"https://github.com/example/workspace\",\"workspace_ready\":true}");

        client.verify(request());

        server.verify();
    }

    /**
     * Verifies that workspace verification throws BAD_GATEWAY if the returned requested course ID
     * does not match the original opening request.
     */
    @Test
    void rejectsWorkspaceWithDifferentRequestedCourse() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + UUID.randomUUID()
                + "\",\"versionCommitSha\":\"git-sha-owned-by-t05\""
                + ",\"repository_url\":\"https://github.com/example/workspace\",\"workspace_ready\":true}");

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.BAD_GATEWAY));
        server.verify();
    }

    /**
     * Verifies that an inline attempt (code completion or bug hunting) is confirmed from
     * the READY status even without a repository URL, since it resolves in the browser.
     */
    @Test
    void verifyAcceptsReadyStatusWithoutRepository() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"READY\",\"repository_url\":null,\"workspace_ready\":true}");

        client.verify(request());

        server.verify();
    }

    /**
     * Verifies that a provisioning still in progress stays retryable while Tema 05 creates
     * the workspace in the background, and that a failed provisioning is definitive and
     * marked so the pending attempt gets closed instead of resumed forever. The failure
     * answers the contract 503 of a cancelled workspace, not a conflict.
     */
    @ParameterizedTest
    @CsvSource({
            "PROVISIONING, SERVICE_UNAVAILABLE, PRACTICAL_ATTEMPT_UNAVAILABLE, false",
            "FAILED, SERVICE_UNAVAILABLE, PRACTICAL_WORKSPACE_FAILED, true"})
    void verifyRejectsNonReadyStatuses(
            String remoteStatus, HttpStatus expectedStatus, String expectedCode, boolean expectedClose) {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"" + remoteStatus + "\",\"workspace_ready\":false}");

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(expectedStatus);
                    assertThat(failure.getCode()).isEqualTo(expectedCode);
                    assertThat(failure.closesProvisioning()).isEqualTo(expectedClose);
                });
        server.verify();
    }

    /**
     * Verifies that an attempt is rejected with SERVICE_UNAVAILABLE when Tema 05 indicates that
     * the workspace is not yet ready.
     */
    @Test
    void rejectsUnreadyWorkspaceWithoutStartingTheAttempt() throws Exception {
        PracticalAttemptProvisioningStatusResponse status = new PracticalAttemptProvisioningStatusResponse(
                ATTEMPT_ID, STUDENT_ID, COURSE_ID.toString(), "", COURSE_ID, false);
        MockRestServiceServer server = statusServer(new ObjectMapper().writeValueAsString(status));

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    /**
     * Verifies that a 404 response from Tema 05 is treated as an unconfirmed attempt,
     * throwing SERVICE_UNAVAILABLE to allow retry.
     */
    @Test
    void treatsMissingRemoteAttemptAsUnconfirmed() {
        MockRestServiceServer server = newServer();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOf(PracticalAttemptProvisioningException.class)
                .satisfies(exception -> assertThat(((PracticalAttemptProvisioningException) exception).getStatus())
                        .isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    @Test
    void abortAcceptsDurableMissingRowFenceAcknowledgement() {
        MockRestServiceServer server = abortServer(abortJson(ATTEMPT_ID, ABORT_KEY, "ABORTED"));

        PracticalAttemptAbortResponse response = client.abort(abortRequest(), null);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.abortKey()).isEqualTo(ABORT_KEY);
        assertThat(response.cleanupState()).isEqualTo("NOT_REQUIRED");
        assertThat(response.cleanupConfirmed()).isTrue();
        server.verify();
    }

    @Test
    void abortRejectsAcknowledgementForAnotherAttempt() {
        MockRestServiceServer server = abortServer(abortJson(UUID.randomUUID(), ABORT_KEY, "ABORTED"));

        assertAbortAckIsInvalid(() -> client.abort(abortRequest(), null));
        server.verify();
    }

    @Test
    void abortRejectsAcknowledgementWithAnotherAbortKey() {
        MockRestServiceServer server = abortServer(abortJson(ATTEMPT_ID, UUID.randomUUID(), "ABORTED"));

        assertAbortAckIsInvalid(() -> client.abort(abortRequest(), null));
        server.verify();
    }

    @Test
    void abortRejectsAcknowledgementWithoutTheCallerAbortKey() {
        MockRestServiceServer server = abortServer(abortJsonWithoutKey(ATTEMPT_ID));

        assertAbortAckIsInvalid(() -> client.abort(abortRequest(), null));
        server.verify();
    }

    @Test
    void abortRejectsAcknowledgementThatIsNotAborted() {
        MockRestServiceServer server = abortServer(abortJson(ATTEMPT_ID, ABORT_KEY, "PROVISIONING"));

        assertAbortAckIsInvalid(() -> client.abort(abortRequest(), null));
        server.verify();
    }

    @Test
    void abortMapsPlainNotFoundToRetryableUnavailability() {
        MockRestServiceServer server = abortServerWithStatus(HttpStatus.NOT_FOUND);

        assertThatThrownBy(() -> client.abort(abortRequest(), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ABORT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.closesProvisioning()).isFalse();
                });
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"attempt_id", "student_id"})
    void rejectsWorkspaceForDifferentAttemptOrStudent(String mismatchedField) {
        UUID responseAttempt = "attempt_id".equals(mismatchedField) ? UUID.randomUUID() : ATTEMPT_ID;
        UUID responseStudent = "student_id".equals(mismatchedField) ? UUID.randomUUID() : STUDENT_ID;
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + responseAttempt
                + "\",\"student_id\":\"" + responseStudent + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"repository_url\":\"https://github.com/example/workspace\",\"workspace_ready\":true}");

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        server.verify();
    }

    @Test
    void rejectsEmptySuccessfulResponseAsInvalidUpstreamData() {
        MockRestServiceServer server = statusServer("");

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        server.verify();
    }

    @Test
    void keepsReadyFlagInsufficientWhenRepositoryIsBlank() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"repository_url\":\"  \",\"workspace_ready\":true}");

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 429, 500, 503})
    void mapsGatewayFailuresToRetryableUnavailability(int status) {
        MockRestServiceServer server = newServer();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andRespond(withStatus(HttpStatus.valueOf(status)));

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    @Test
    void mapsServiceTokenFailureWithoutCallingTheGateway() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, SERVICE_ID, SCOPE));
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("token unavailable"));

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    /**
     * Verifies that a response without an explicit status falls back to READY only when the legacy
     * readiness flag and the repository URL are present.
     */
    @Test
    void readFallsBackToWorkspaceReadyWhenStatusIsMissing() {
        MockRestServiceServer server = statusServer(readyJson());

        PracticalWorkspaceStatus status = client.read(request());

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.READY);
        assertThat(status.failureCode()).isNull();
        server.verify();
    }

    /**
     * Verifies that a response without an explicit status and without a confirmed workspace is
     * reported as still provisioning.
     */
    @Test
    void readFallsBackToProvisioningWhenStatusIsMissingAndWorkspaceIsNotReady() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"workspace_ready\":false}");

        PracticalWorkspaceStatus status = client.read(request());

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.PROVISIONING);
        assertThat(status.failureCode()).isNull();
        server.verify();
    }

    /**
     * Verifies that a pending workspace is accepted with a null repository URL while identity matches.
     */
    @Test
    void readAcceptsProvisioningWithNullRepositoryUrl() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"PROVISIONING\",\"workspace_ready\":false}");

        PracticalWorkspaceStatus status = client.read(request());

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.PROVISIONING);
        server.verify();
    }

    /**
     * Verifies that a failed provisioning reports its remote failure code so the attempt can be cancelled.
     */
    @Test
    void readReportsFailureCodeWhenProvisioningFailed() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"FAILED\",\"failure_code\":\"TEMPLATE_MISMATCH\""
                + ",\"workspace_ready\":false}");

        PracticalWorkspaceStatus status = client.read(request());

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.FAILED);
        assertThat(status.failureCode()).isEqualTo("TEMPLATE_MISMATCH");
        server.verify();
    }

    /**
     * Verifies that an explicit READY state is trusted even without a repository URL:
     * inline attempts (code completion and bug hunting) have no repository by design,
     * and Practical's schema guarantees READY means resolvable for every challenge type.
     */
    @Test
    void readAcceptsReadyStatusWithoutRepository() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"READY\",\"repository_url\":null,\"workspace_ready\":true}");

        PracticalWorkspaceStatus status = client.read(request());

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.READY);
        assertThat(status.failureCode()).isNull();
        server.verify();
    }

    /**
     * Verifies that an unknown explicit status is rejected as invalid upstream data.
     */
    @Test
    void readRejectsUnknownStatus() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"PENDING\",\"workspace_ready\":false}");

        assertThatThrownBy(() -> client.read(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        server.verify();
    }

    /**
     * Verifies that a blank explicit status is malformed and does not silently fall back to workspace_ready.
     */
    @Test
    void readRejectsBlankStatusInsteadOfFallingBack() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"\",\"workspace_ready\":true"
                + ",\"repository_url\":\"https://github.com/example/workspace\"}");

        assertThatThrownBy(() -> client.read(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        server.verify();
    }

    /**
     * Verifies that a status read for a different attempt is rejected before it can activate the wrong attempt.
     */
    @Test
    void readRejectsWorkspaceForDifferentAttempt() {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + UUID.randomUUID()
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"PROVISIONING\",\"workspace_ready\":false}");

        assertThatThrownBy(() -> client.read(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        server.verify();
    }

    /**
     * Verifies that an unavailable status read stays retryable for the provisioning sweep.
     */
    @Test
    void readMapsTransportFailuresToRetryableUnavailability() {
        MockRestServiceServer server = newServer();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.read(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class,
                        failure -> assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        server.verify();
    }

    /**
     * Verifies that verification keeps the legacy client while provisioning reads use the async client.
     */
    @Test
    void readUsesTheAsyncClientWhileVerifyKeepsTheLegacyClient() {
        RestClient.Builder legacyBuilder = RestClient.builder().baseUrl("http://legacy.test");
        MockRestServiceServer legacyServer = MockRestServiceServer.bindTo(legacyBuilder).build();
        RestClient.Builder asyncBuilder = RestClient.builder().baseUrl("http://async.test");
        MockRestServiceServer asyncServer = MockRestServiceServer.bindTo(asyncBuilder).build();
        client = new GatewayPracticalAttemptStatusClient(legacyBuilder.build(), asyncBuilder.build(),
                tokenProvider, new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, SERVICE_ID, SCOPE));
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE)).thenReturn("service-token");
        legacyServer.expect(requestTo("http://legacy.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andRespond(withSuccess(readyJson(), MediaType.APPLICATION_JSON));
        asyncServer.expect(requestTo("http://async.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andRespond(withSuccess(provisioningJson(), MediaType.APPLICATION_JSON));

        client.verify(request());
        assertThat(client.read(request()).state()).isEqualTo(PracticalWorkspaceStatus.State.PROVISIONING);

        legacyServer.verify();
        asyncServer.verify();
    }

    @Test
    void verifyFailsWhenStatusRouteIsNotConfigured() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, "  ", SERVICE_ID, SCOPE));

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void verifyUsesOrganizationScopedTokenWhenOrganizationIsProvided() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, SERVICE_ID, SCOPE));
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, ORGANIZATION_ID)).thenReturn("org-token");
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer org-token"))
                .andRespond(withSuccess(readyJson(), MediaType.APPLICATION_JSON));

        client.verify(request(), ORGANIZATION_ID);

        server.verify();
    }

    @ParameterizedTest
    @MethodSource("technicalAbortMarkers")
    void verifyClosesProvisioningWhenRemoteAttemptWasTechnicallyAborted(
            String abortFields, String expectedToken) {
        MockRestServiceServer server = statusServer("{\"attempt_id\":\"" + ATTEMPT_ID
                + "\",\"student_id\":\"" + STUDENT_ID + "\",\"course_id\":\"" + COURSE_ID
                + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"READY\"," + abortFields + ",\"workspace_ready\":true}");

        assertThatThrownBy(() -> client.verify(request()))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_WORKSPACE_FAILED");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.closesProvisioning()).isTrue();
                    assertThat(failure.getMessage()).contains(expectedToken);
                });
        server.verify();
    }

    @Test
    void activateFailsWhenRouteIsNotConfigured() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, null, ABORT_PATH, SERVICE_ID, SCOPE));

        assertThatThrownBy(() -> client.activate(activationRequest("sess-1"), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void activateSucceedsWithOrganizationTokenAndMatchingAck() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(
                        PATH, STATUS_PATH, ACTIVATION_PATH, ABORT_PATH, SERVICE_ID, SCOPE));
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, ORGANIZATION_ID)).thenReturn("org-token");
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer org-token"))
                .andRespond(withSuccess(
                        activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", true,
                                STARTED_AT, ACTIVATED_AT, DEADLINE, "sess-1"),
                        MediaType.APPLICATION_JSON));

        PracticalAttemptActivationResponse response = client.activate(activationRequest("sess-1"), ORGANIZATION_ID);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.dataPlaneAllowed()).isTrue();
        assertThat(response.desktopSessionId()).isEqualTo("sess-1");
        server.verify();
    }

    @Test
    void activateMapsTokenFailureAndTransportTimeoutToRetryableUnavailability() {
        RestClient.Builder tokenFailBuilder = RestClient.builder().baseUrl("http://gateway.test");
        client = new GatewayPracticalAttemptStatusClient(tokenFailBuilder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(
                        PATH, STATUS_PATH, ACTIVATION_PATH, ABORT_PATH, SERVICE_ID, SCOPE));
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("no token"));

        assertThatThrownBy(() -> client.activate(activationRequest(null), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });

        MockRestServiceServer server = activationRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andRespond(withException(new SocketTimeoutException("read timed out")));

        assertThatThrownBy(() -> client.activate(activationRequest(null), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
        server.verify();
    }

    @Test
    void activateMapsNonConflictHttpErrorToRetryableUnavailability() {
        MockRestServiceServer server = activationRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.activate(activationRequest(null), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.closesProvisioning()).isFalse();
                });
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"code\":\"OTHER\",\"retryable\":true}",
            "{\"code\":\"ATTEMPT_NOT_READY\"}",
            "{\"code\":\"DESKTOP_NOT_CONNECTED\"}",
            "{\"code\":\"DESKTOP_SESSION_CHANGED\"}"})
    void activateMapsRetryableConflictsToPendingActivation(String body) {
        MockRestServiceServer server = activationRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(body));

        assertThatThrownBy(() -> client.activate(activationRequest(null), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ACTIVATION_PENDING");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.closesProvisioning()).isFalse();
                });
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({
            "'{\"code\":\"ACTIVATION_DEADLINE_PASSED\"}', PRACTICAL_ACTIVATION_DEADLINE_PASSED",
            "'{\"code\":\"ATTEMPT_ABORTED\"}', PRACTICAL_ATTEMPT_ABORTED",
            "'{\"code\":\"ALREADY_ACTIVATED\"}', PRACTICAL_ALREADY_ACTIVATED",
            "'{\"code\":\"UNKNOWN_REASON\",\"retryable\":false}', PRACTICAL_ACTIVATION_CONFLICT",
            "'', PRACTICAL_ACTIVATION_CONFLICT",
            "'not-json', PRACTICAL_ACTIVATION_CONFLICT"})
    void activateMapsTerminalConflictsToClosingFailures(String body, String expectedCode) {
        MockRestServiceServer server = activationRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(body));

        assertThatThrownBy(() -> client.activate(activationRequest(null), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo(expectedCode);
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.closesProvisioning()).isTrue();
                });
        server.verify();
    }

    @Test
    void activateRejectsOversizedConflictProblemBodyAsTerminalConflict() {
        MockRestServiceServer server = activationRouting();
        String oversized = "{\"code\":\"ATTEMPT_NOT_READY\",\"detail\":\"" + "x".repeat(16_500) + "\"}";
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body(oversized));

        assertThatThrownBy(() -> client.activate(activationRequest(null), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ACTIVATION_CONFLICT");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.closesProvisioning()).isTrue();
                });
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "empty",
            "wrong_attempt",
            "wrong_key",
            "wrong_status",
            "data_plane_blocked",
            "null_started_at",
            "null_activated_at",
            "mismatched_started_at",
            "mismatched_deadline",
            "mismatched_session"})
    void activateRejectsMismatchedOrIncompleteAcknowledgement(String variant) {
        MockRestServiceServer server = activationRouting();
        String body = switch (variant) {
            case "empty" -> "";
            case "wrong_attempt" -> activationJson(UUID.randomUUID(), ACTIVATION_KEY, "ACTIVATED", true,
                    STARTED_AT, ACTIVATED_AT, DEADLINE, "sess-1");
            case "wrong_key" -> activationJson(ATTEMPT_ID, UUID.randomUUID(), "ACTIVATED", true,
                    STARTED_AT, ACTIVATED_AT, DEADLINE, "sess-1");
            case "wrong_status" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "PENDING", true,
                    STARTED_AT, ACTIVATED_AT, DEADLINE, "sess-1");
            case "data_plane_blocked" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", false,
                    STARTED_AT, ACTIVATED_AT, DEADLINE, "sess-1");
            case "null_started_at" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", true,
                    null, ACTIVATED_AT, DEADLINE, "sess-1");
            case "null_activated_at" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", true,
                    STARTED_AT, null, DEADLINE, "sess-1");
            case "mismatched_started_at" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", true,
                    STARTED_AT.plusSeconds(5), ACTIVATED_AT, DEADLINE, "sess-1");
            case "mismatched_deadline" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", true,
                    STARTED_AT, ACTIVATED_AT, DEADLINE.plusSeconds(5), "sess-1");
            case "mismatched_session" -> activationJson(ATTEMPT_ID, ACTIVATION_KEY, "ACTIVATED", true,
                    STARTED_AT, ACTIVATED_AT, DEADLINE, "sess-other");
            default -> throw new IllegalArgumentException(variant);
        };
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/activate"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.activate(activationRequest("sess-1"), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ACTIVATION_INVALID_RESPONSE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                });
        server.verify();
    }

    @Test
    void abortFailsWhenRouteIsNotConfigured() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, SERVICE_ID, SCOPE));

        assertThatThrownBy(() -> client.abort(abortRequest(), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void abortUsesOrganizationTokenAndMapsTokenAndTransportFailures() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, null, ABORT_PATH, SERVICE_ID, SCOPE));
        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE, ORGANIZATION_ID)).thenReturn("org-token");
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/abort"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer org-token"))
                .andRespond(withException(new SocketTimeoutException("timeout")));

        assertThatThrownBy(() -> client.abort(abortRequest(), ORGANIZATION_ID))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
        server.verify();

        when(tokenProvider.tokenFor(SERVICE_ID, SCOPE))
                .thenThrow(new ServiceTokenUnavailableException("no token"));
        assertThatThrownBy(() -> client.abort(abortRequest(), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void abortMapsConflictAlreadyActivatedToReconciliationCode() {
        MockRestServiceServer server = abortRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/abort"))
                .andRespond(withStatus(HttpStatus.CONFLICT)
                        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                        .body("{\"code\":\"ALREADY_ACTIVATED\"}"));

        assertThatThrownBy(() -> client.abort(abortRequest(), null))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ALREADY_ACTIVATED");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                    assertThat(failure.closesProvisioning()).isFalse();
                });
        server.verify();
    }

    private static Stream<Arguments> technicalAbortMarkers() {
        return Stream.of(
                Arguments.of("\"technical_aborted_at\":\"2026-11-02T22:10:00Z\",\"technical_abort_reason\":\"HOST_LOST\"",
                        "HOST_LOST"),
                Arguments.of("\"activation_state\":\"ABORTED\"", "PRACTICAL_TECHNICAL_ABORT"));
    }

    private PracticalAttemptActivationRequest activationRequest(String desktopSessionId) {
        return new PracticalAttemptActivationRequest(
                ATTEMPT_ID, STUDENT_ID, COURSE_ID, desktopSessionId, STARTED_AT, DEADLINE, ACTIVATION_KEY, null, null);
    }

    private MockRestServiceServer activationRouting() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(
                        PATH, STATUS_PATH, ACTIVATION_PATH, ABORT_PATH, SERVICE_ID, SCOPE));
        doReturn("service-token").when(tokenProvider).tokenFor(SERVICE_ID, SCOPE);
        return server;
    }

    private String activationJson(
            UUID attemptId,
            UUID activationKey,
            String status,
            boolean dataPlaneAllowed,
            Instant startedAt,
            Instant activatedAt,
            Instant deadline,
            String desktopSessionId) {
        return WIRE_MAPPER.writeValueAsString(new PracticalAttemptActivationResponse(attemptId, status,
                startedAt, activatedAt, deadline, dataPlaneAllowed, false, activationKey, desktopSessionId));
    }

    /**
     * Builds a legacy response without the additive status field.
     *
     * @return JSON body with a ready workspace
     */
    private String readyJson() {
        return "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"repository_url\":\"https://github.com/example/workspace\",\"workspace_ready\":true}";
    }

    /**
     * Builds a response with an explicit pending provisioning status and no repository URL.
     *
     * @return JSON body still provisioning
     */
    private String provisioningJson() {
        return "{\"attempt_id\":\"" + ATTEMPT_ID + "\",\"student_id\":\"" + STUDENT_ID
                + "\",\"course_id\":\"" + COURSE_ID + "\",\"requested_course_id\":\"" + COURSE_ID
                + "\",\"status\":\"PROVISIONING\",\"workspace_ready\":false}";
    }

    /**
     * Constructs a standard practical attempt creation request for tests.
     *
     * @return creation request populated with test constants
     */
    private PracticalAttemptCreationRequest request() {
        return new PracticalAttemptCreationRequest(ATTEMPT_ID, CHALLENGE_ID, STUDENT_ID, COURSE_ID);
    }

    /**
     * Binds a mock REST server expecting a GET request to the status route with the service token.
     *
     * @param responseJson JSON body to return from the status endpoint
     * @return configured mock server instance
     */
    private MockRestServiceServer statusServer(String responseJson) {
        MockRestServiceServer server = newServer();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/provisioning-status"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));
        return server;
    }

    /**
     * Builds the technical-abort request used by the wire tests.
     *
     * @return abort request with the fixed attempt and abort identity
     */
    private PracticalAttemptAbortRequest abortRequest() {
        return new PracticalAttemptAbortRequest(ATTEMPT_ID, ABORT_KEY, "PROVIDER_TERMINAL_FAILURE", null);
    }

    /**
     * Builds a terminal abort answer, including the durable missing-row fence fields.
     *
     * @param attemptId attempt echoed by Tema 05
     * @param abortKey abort identity echoed by Tema 05
     * @param status abort status echoed by Tema 05
     * @return JSON body of the abort answer
     */
    private String abortJson(UUID attemptId, UUID abortKey, String status) {
        return "{\"attempt_id\":\"" + attemptId + "\",\"status\":\"" + status
                + "\",\"abort_key\":\"" + abortKey + "\",\"aborted_at\":\"2026-11-02T23:15:06Z\""
                + ",\"already_aborted\":false,\"reason\":\"PROVIDER_TERMINAL_FAILURE\""
                + ",\"revoked_sessions\":0,\"revoked_pairing_codes\":0"
                + ",\"cleanup_state\":\"NOT_REQUIRED\",\"cleanup_confirmed\":true,\"cleanup_reason\":null}";
    }

    /**
     * Builds an abort answer that omits the caller abort-key echo.
     *
     * @param attemptId attempt echoed by Tema 05
     * @return JSON body without abort_key
     */
    private String abortJsonWithoutKey(UUID attemptId) {
        return "{\"attempt_id\":\"" + attemptId + "\",\"status\":\"ABORTED\""
                + ",\"aborted_at\":\"2026-11-02T23:15:06Z\",\"already_aborted\":false"
                + ",\"reason\":\"PROVIDER_TERMINAL_FAILURE\",\"cleanup_state\":\"NOT_REQUIRED\""
                + ",\"cleanup_confirmed\":true}";
    }

    /**
     * Asserts that a malformed abort acknowledgement fails closed without confirming the abort.
     *
     * @param call client invocation that must be rejected
     */
    private static void assertAbortAckIsInvalid(ThrowingCallable call) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ABORT_INVALID_RESPONSE");
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                });
    }

    /**
     * Binds a mock REST server expecting a POST to the abort route with the service token.
     *
     * @param responseJson JSON body to return from the abort endpoint
     * @return configured mock server instance
     */
    private MockRestServiceServer abortServer(String responseJson) {
        MockRestServiceServer server = abortRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/abort"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));
        return server;
    }

    /**
     * Binds a mock REST server answering the abort route with an error status.
     *
     * @param status error status returned by the abort endpoint
     * @return configured mock server instance
     */
    private MockRestServiceServer abortServerWithStatus(HttpStatus status) {
        MockRestServiceServer server = abortRouting();
        server.expect(requestTo("http://gateway.test" + PATH + "/" + ATTEMPT_ID + "/abort"))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer service-token"))
                .andRespond(withStatus(status));
        return server;
    }

    /**
     * Configures a client with the configured technical-abort route.
     *
     * @return freshly initialized mock server
     */
    private MockRestServiceServer abortRouting() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, null, ABORT_PATH, SERVICE_ID, SCOPE));
        doReturn("service-token").when(tokenProvider).tokenFor(SERVICE_ID, SCOPE);
        return server;
    }

    /**
     * Instantiates the status client with the mock REST server builder and token provider stub.
     *
     * @return freshly initialized mock server
     */
    private MockRestServiceServer newServer() {
        RestClient.Builder builder = RestClient.builder().baseUrl("http://gateway.test");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        client = new GatewayPracticalAttemptStatusClient(builder.build(), tokenProvider,
                new PracticalChallengeGatewayProperties(PATH, STATUS_PATH, SERVICE_ID, SCOPE));
        doReturn("service-token").when(tokenProvider).tokenFor(SERVICE_ID, SCOPE);
        return server;
    }
}
