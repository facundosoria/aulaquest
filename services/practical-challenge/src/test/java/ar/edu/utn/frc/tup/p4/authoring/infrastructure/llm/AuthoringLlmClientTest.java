package ar.edu.utn.frc.tup.p4.authoring.infrastructure.llm;

import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationEntity;
import ar.edu.utn.frc.tup.p4.authoring.domain.AuthoringOperationStatus;
import ar.edu.utn.frc.tup.p4.authoring.infrastructure.AuthoringLlmProperties;
import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import com.github.tomakehurst.wiremock.stubbing.Scenario;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * HTTP contract of the LLM authoring client against a real RestClient and a
 * local HTTP stub: exact M2M headers, replay, one-shot 401, bounded transient
 * classification and the narrow change-set not-ready conflict.
 */
class AuthoringLlmClientTest {

    private static final String SUBMIT_PATH =
            "/api/llm/v1/courses/cohort-1/practical-change-set-requests";

    private static final String STATUS_PATH = SUBMIT_PATH + "/remote-1";

    private static final String CHANGE_SET_PATH = STATUS_PATH + "/change-set";

    private static final String TEACHER = "11111111-1111-4111-8111-111111111111";

    private static final String OTHER_TEACHER = "22222222-2222-4222-8222-222222222222";

    private static final String TRACE_PARENT =
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    private static final String SUBMIT_BODY = "{\"challenge_id\":\"challenge-1\","
            + "\"base_revision\":\"base\",\"snapshot_sha256\":\"snapshot\","
            + "\"instruction\":\"instruction\","
            + "\"snapshot\":[{\"path\":\"a.txt\",\"content\":\"old\",\"sha256\":\"before\"}]}";

    @RegisterExtension
    static final WireMockExtension WIRE_MOCK = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort()).build();

    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static final String ORGANIZATION_QUERY = "?organization_id=" + ORGANIZATION;

    private AuthoringLlmClient client;

    private PersistedOrganizationLookup organizations;

    private final Map<UUID, List<String>> tokenSequences = new HashMap<>();

    private final Map<UUID, Integer> tokenCalls = new HashMap<>();

    @BeforeEach
    void setUp() {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(2));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        // The assertions own retries; the auto-selected Apache factory sleeps Retry-After internally.
        RestClient gateway = RestClient.builder().baseUrl(WIRE_MOCK.baseUrl())
                .requestFactory(requestFactory).build();
        organizations = mock(PersistedOrganizationLookup.class);
        when(organizations.ofChallenge("challenge-1")).thenReturn(Optional.of(ORGANIZATION));
        tokenSequences.clear();
        tokenCalls.clear();
        setTokenSequence(TEACHER, "token-1");
        setTokenSequence(OTHER_TEACHER, "token-1");
        client = new AuthoringLlmClient(gateway,
                new ServiceTokenClient((audience, scopes, actor, organizationId) -> serviceToken(actor)),
                new AuthoringLlmProperties(), organizations);
    }

    @Test
    void submitSendsTheExactContractHeadersAndReplaysTheSameIdempotencyKey() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .inScenario("submit")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("replayed")
                .willReturn(aResponse().withStatus(202).withHeader("Content-Type", "application/json")
                        .withBody("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .inScenario("submit")
                .whenScenarioStateIs("replayed")
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));

        assertThat(client.submit(operation()).durableRequestId()).isEqualTo("remote-1");
        assertThat(client.submit(operation()).durableRequestId()).isEqualTo("remote-1");

        WIRE_MOCK.verify(2, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withoutHeader("X-Delegated-User")
                .withHeader("X-Request-Id", equalTo("request-1"))
                .withHeader("traceparent", equalTo(TRACE_PARENT))
                .withHeader("Idempotency-Key", equalTo("idempotency-1"))
                .withHeader("Content-Type", containing("application/json"))
                .withRequestBody(equalToJson(SUBMIT_BODY)));
    }

    @Test
    void everyAuthoringCallCarriesThePersistedChallengeOrganization() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));
        WIRE_MOCK.stubFor(get(urlEqualTo(STATUS_PATH + ORGANIZATION_QUERY))
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));
        WIRE_MOCK.stubFor(get(urlEqualTo(CHANGE_SET_PATH + ORGANIZATION_QUERY))
                .willReturn(okJson("{}")));

        client.submit(operation());
        client.status(operation());
        assertThat(client.changeSet(operation())).isEqualTo("{}");

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)));
        WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo(STATUS_PATH + ORGANIZATION_QUERY)));
        WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo(CHANGE_SET_PATH + ORGANIZATION_QUERY)));
    }

    @Test
    void aChallengeWithoutPersistedOrganizationFailsBeforeAnyNetworkCall() {
        when(organizations.ofChallenge("challenge-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOf(AuthoringLlmContractException.class);
        assertThatThrownBy(() -> client.status(operation()))
                .isInstanceOf(AuthoringLlmContractException.class);

        assertThat(WIRE_MOCK.getAllServeEvents()).isEmpty();
    }

    @Test
    void eachTeacherGetsItsOwnSignedDelegationAndTokensAreNotShared() {
        setTokenSequence(TEACHER, "token-a");
        setTokenSequence(OTHER_TEACHER, "token-b");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));

        client.submit(operation());
        client.submit(operation(OTHER_TEACHER));
        client.submit(operation());

        WIRE_MOCK.verify(2, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-a")));
        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-b")));
    }

    @Test
    void unauthorizedRefreshesOnlyTheTokenOfTheRejectedTeacher() {
        setTokenSequence(OTHER_TEACHER, "token-b");
        setTokenSequence(TEACHER, "token-a1", "token-a2");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-a1"))
                .willReturn(aResponse().withStatus(401)));
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-a2"))
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-b"))
                .willReturn(okJson("{\"id\":\"remote-2\",\"status\":\"PENDING\"}")));

        client.submit(operation(OTHER_TEACHER));
        assertThat(client.submit(operation()).durableRequestId()).isEqualTo("remote-1");
        client.submit(operation(OTHER_TEACHER));

    }

    @Test
    void aTeacherThatIsNotAUuidFailsBeforeAnyNetworkCall() {
        assertThatThrownBy(() -> client.submit(operation("teacher-1")))
                .isInstanceOf(AuthoringLlmContractException.class);
        assertThatThrownBy(() -> client.submit(operation(null)))
                .isInstanceOf(AuthoringLlmContractException.class);

        assertThat(WIRE_MOCK.getAllServeEvents()).isEmpty();
    }

    @Test
    void unauthorizedInvalidatesTheTokenAndRetriesExactlyOnce() {
        setTokenSequence(TEACHER, "token-1", "token-2");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .inScenario("auth")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retried")
                .willReturn(aResponse().withStatus(401)));
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .inScenario("auth")
                .whenScenarioStateIs("retried")
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));

        assertThat(client.submit(operation()).durableRequestId()).isEqualTo("remote-1");

        WIRE_MOCK.verify(2, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)));
        WIRE_MOCK.verify(postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-2")));
    }

    @Test
    void unauthorizedInvalidatesTheExactTeacherAndOrganizationIdentity() {
        ServiceTokenClient tokens = mock(ServiceTokenClient.class);
        UUID teacher = UUID.fromString(TEACHER);
        when(tokens.token("llm-service", "llm.generator.manage", teacher, ORGANIZATION))
                .thenReturn("token-1", "token-2");
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        RestClient gateway = RestClient.builder().baseUrl(WIRE_MOCK.baseUrl())
                .requestFactory(requestFactory).build();
        client = new AuthoringLlmClient(gateway, tokens, new AuthoringLlmProperties(), organizations);
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .inScenario("identity")
                .whenScenarioStateIs(Scenario.STARTED)
                .willSetStateTo("retried")
                .willReturn(aResponse().withStatus(401)));
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .inScenario("identity")
                .whenScenarioStateIs("retried")
                .willReturn(okJson("{\"id\":\"remote-1\",\"status\":\"PENDING\"}")));

        assertThat(client.submit(operation()).durableRequestId()).isEqualTo("remote-1");

        verify(tokens).invalidate("llm-service", "llm.generator.manage", teacher, ORGANIZATION);
    }

    @Test
    void aSecondUnauthorizedResponseIsPermanentAndStopsRetrying() {
        setTokenSequence(TEACHER, "token-1", "token-2");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)).willReturn(aResponse().withStatus(401)));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOf(AuthoringLlmContractException.class);

        WIRE_MOCK.verify(2, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)));
    }

    @Test
    void aRateLimitCarriesTheRetryAfterSeconds() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", "120")));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOfSatisfying(AuthoringLlmTransientException.class,
                        failure -> assertThat(failure.getRetryAfter()).isEqualTo(Duration.ofSeconds(120)));
    }

    @Test
    void aRateLimitCarriesTheRetryAfterHttpDate() {
        setTokenSequence(TEACHER, "token-1");
        String retryAt = DateTimeFormatter.RFC_1123_DATE_TIME.format(
                ZonedDateTime.now(ZoneOffset.UTC).plusSeconds(120));
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .willReturn(aResponse().withStatus(429).withHeader("Retry-After", retryAt)));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOfSatisfying(AuthoringLlmTransientException.class,
                        failure -> assertThat(failure.getRetryAfter())
                                .isBetween(Duration.ofSeconds(100), Duration.ofSeconds(130)));
    }

    @Test
    void aServerErrorIsTransient() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOfSatisfying(AuthoringLlmTransientException.class,
                        failure -> assertThat(failure.getRetryAfter()).isNull());
    }

    @Test
    void aTransportFailureIsTransient() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .willReturn(aResponse().withFault(Fault.CONNECTION_RESET_BY_PEER)));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOf(AuthoringLlmTransientException.class);
    }

    @Test
    void aContractRejectionIsPermanent() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)).willReturn(aResponse().withStatus(422)));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOf(AuthoringLlmContractException.class);

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)));
    }

    @Test
    void aGoneResponseIsExpired() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)).willReturn(aResponse().withStatus(410)));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOf(AuthoringLlmExpiredException.class);
    }

    @Test
    void onlyTheChangeSetNotReadyConflictIsTransient() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(get(urlEqualTo(CHANGE_SET_PATH + ORGANIZATION_QUERY))
                .willReturn(aResponse().withStatus(409).withBody("{\"code\":\"authoring_not_ready\"}")));

        assertThatThrownBy(() -> client.changeSet(operation()))
                .isInstanceOf(AuthoringLlmTransientException.class);

        WIRE_MOCK.verify(getRequestedFor(urlEqualTo(CHANGE_SET_PATH + ORGANIZATION_QUERY))
                .withHeader("Authorization", equalTo("Bearer token-1"))
                .withoutHeader("X-Delegated-User")
                .withHeader("X-Request-Id", equalTo("request-1"))
                .withHeader("traceparent", equalTo(TRACE_PARENT))
                .withHeader("Idempotency-Key", equalTo("idempotency-1")));
    }

    @Test
    void aSubmitConflictIsPermanent() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(post(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY))
                .willReturn(aResponse().withStatus(409).withBody("{\"code\":\"authoring_not_ready\"}")));

        assertThatThrownBy(() -> client.submit(operation()))
                .isInstanceOf(AuthoringLlmContractException.class);

        WIRE_MOCK.verify(1, postRequestedFor(urlEqualTo(SUBMIT_PATH + ORGANIZATION_QUERY)));
    }

    @Test
    void aStatusConflictIsPermanent() {
        setTokenSequence(TEACHER, "token-1");
        WIRE_MOCK.stubFor(get(urlEqualTo(STATUS_PATH + ORGANIZATION_QUERY))
                .willReturn(aResponse().withStatus(409).withBody("{\"code\":\"authoring_not_ready\"}")));

        assertThatThrownBy(() -> client.status(operation()))
                .isInstanceOf(AuthoringLlmContractException.class);
    }

    private String serviceToken(UUID actor) {
        List<String> tokens = tokenSequences.getOrDefault(actor, List.of("token-1"));
        int call = tokenCalls.merge(actor, 1, Integer::sum) - 1;
        return tokens.get(Math.min(call, tokens.size() - 1));
    }

    private void setTokenSequence(String teacher, String... tokens) {
        UUID actor = UUID.fromString(teacher);
        tokenSequences.put(actor, List.of(tokens));
        tokenCalls.remove(actor);
    }

    private static AuthoringOperationEntity operation() {
        return operation(TEACHER);
    }

    private static AuthoringOperationEntity operation(String teacher) {
        Instant now = Instant.parse("2026-10-22T12:00:00Z");
        return AuthoringOperationEntity.builder()
                .id("operation-1")
                .challengeId("challenge-1")
                .teacherId(teacher)
                .courseCohortId("cohort-1")
                .idempotencyKey("idempotency-1")
                .payloadSha256("payload")
                .baseRevision("base")
                .snapshotSha256("snapshot")
                .instruction("instruction")
                .snapshot("[{\"path\":\"a.txt\",\"content\":\"old\",\"sha256\":\"before\"}]")
                .status(AuthoringOperationStatus.ACCEPTED)
                .remoteRequestId("remote-1")
                .dispatchAttempts(1)
                .nextDispatchAt(now)
                .nextPollAt(now)
                .expiresAt(now.plusSeconds(600))
                .requestId("request-1")
                .traceparent(TRACE_PARENT)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
