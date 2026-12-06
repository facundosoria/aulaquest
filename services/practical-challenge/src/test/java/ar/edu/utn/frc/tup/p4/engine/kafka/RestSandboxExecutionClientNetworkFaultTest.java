package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.sandbox.SandboxExecutionRequest;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxIdempotencyConflictException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxRejectedException;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Resilience of the execution dispatch over a real socket. The client does not retry by itself (the
 * business retry re-sends the POST with the same idempotency key), so every transport failure must
 * surface as {@link SandboxUnavailableException}. The only implicit replay is the HTTP transport's
 * single retry of a {@code 429}/{@code 503}, which is safe because it carries the same key.
 */
class RestSandboxExecutionClientNetworkFaultTest {

    private static final Duration READ_TIMEOUT = Duration.ofMillis(500);

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(options().dynamicPort()).build();

    private RestSandboxExecutionClient client;

    @BeforeEach
    void setUp() {
        RestClient http = RestClient.builder()
                .baseUrl(gateway.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(HttpClientSettings.defaults()
                        .withRedirects(HttpRedirects.DONT_FOLLOW)
                        .withTimeouts(Duration.ofMillis(500), READ_TIMEOUT)))
                .build();
        client = new RestSandboxExecutionClient(http, new SandboxClientProperties(),
                SandboxOrganizationResolverTestSupport.serviceTokens(),
                SandboxOrganizationResolverTestSupport.resolved());
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = {"CONNECTION_RESET_BY_PEER", "EMPTY_RESPONSE",
        "MALFORMED_RESPONSE_CHUNK", "RANDOM_DATA_THEN_CLOSE"})
    void aBrokenConnectionIsUnavailableAndTheDispatchIsSentExactlyOnce(Fault fault) {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withFault(fault)));

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxUnavailableException.class);

        assertThat(gateway.findAll(postRequestedFor(urlPathMatching(".*")))).hasSize(1);
    }

    @Test
    void aSlowGatewayTimesOutAsUnavailableInsteadOfHanging() {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withStatus(202)
                .withBody("{\"executionId\":\"e-1\"}").withFixedDelay((int) READ_TIMEOUT.toMillis() * 4)));

        long started = System.nanoTime();

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504})
    void aTransientStatusIsUnavailableSoTheDispatchIsRetriedLater(int status) {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withStatus(status)));

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxUnavailableException.class);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 403, 422})
    void aPermanentRejectionIsNotRetriedAsIfItWereAnOutage(int status) {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withStatus(status)
                .withBody("{\"code\":\"SANDBOX_BUNDLE_INVALID\"}")));

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxRejectedException.class)
                .isNotInstanceOf(SandboxIdempotencyConflictException.class)
                .hasMessageContaining("SANDBOX_BUNDLE_INVALID");
    }

    @Test
    void theTransportRetriesA503OnceAndEveryCopyCarriesTheSameIdempotencyKey() {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withStatus(503)));

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxUnavailableException.class);

        int sent = gateway.findAll(postRequestedFor(urlPathMatching(".*"))).size();
        assertThat(sent).isBetween(1, 2);
        assertThat(gateway.findAll(postRequestedFor(urlPathMatching(".*")).withHeader("Idempotency-Key",
                equalTo("attempt-1")))).hasSize(sent);
    }

    @Test
    void anIdempotencyConflictIsToldApartFromAnyOtherRejection() {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withStatus(409)
                .withBody("{\"code\":\"SANDBOX_IDEMPOTENCY_CONFLICT\"}")));

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxIdempotencyConflictException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{ not-json", "{}", "[]"})
    void anAcknowledgementWithoutAUsableExecutionIdIsUnavailable(String body) {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withStatus(202).withBody(body)));

        assertThatThrownBy(() -> client.submitExecution(request()))
                .isInstanceOf(SandboxUnavailableException.class);
    }

    @Test
    void everyAttemptCarriesTheSameIdempotencyKeySoAReplayCannotDuplicateTheRun() {
        gateway.stubFor(post(urlPathMatching(".*")).willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));

        assertThatThrownBy(() -> client.submitExecution(request())).isInstanceOf(SandboxUnavailableException.class);
        assertThatThrownBy(() -> client.submitExecution(request())).isInstanceOf(SandboxUnavailableException.class);

        assertThat(gateway.findAll(postRequestedFor(urlPathMatching(".*"))
                .withHeader("Idempotency-Key", equalTo("attempt-1")))).hasSize(2);
    }

    private SandboxExecutionRequest request() {
        return SandboxExecutionRequest.builder()
                .attemptId("attempt-1")
                .profileId("java21-junit")
                .studentId("student-1")
                .courseId("course-1")
                .sourceRepo("owner/attempt")
                .sourceSha("delivered-sha")
                .testsRepo("owner/template")
                .testsSha("pinned-tests-sha")
                .testsPath("tests")
                .idempotencyKey("attempt-1")
                .build();
    }
}
