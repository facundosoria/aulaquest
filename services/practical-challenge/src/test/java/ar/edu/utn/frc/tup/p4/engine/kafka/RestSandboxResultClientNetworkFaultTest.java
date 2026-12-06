package ar.edu.utn.frc.tup.p4.engine.kafka;

import com.github.tomakehurst.wiremock.http.Fault;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;

import java.time.Duration;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Resilience of the claim-check read over a real socket: whatever the network or the gateway does,
 * the caller must see a {@link SandboxResultUnavailableException} (retried) or an
 * {@link InvalidSandboxResultException} (parked), never a raw I/O failure that would escape the
 * listener's retry policy. The {@code RestClient} is built like {@code HttpClientConfig} does, with
 * short timeouts so the slow cases stay fast.
 */
class RestSandboxResultClientNetworkFaultTest {

    private static final String EXECUTION_ID = "0b9f4c1e-5a51-4c1f-9b53-3f1b7d2c9a10";

    private static final String VALID_BODY = "{\"compiled\":true,\"passed\":1,\"total\":1}";

    private static final Duration READ_TIMEOUT = Duration.ofMillis(500);

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(options().dynamicPort()).build();

    private SandboxClientProperties properties;

    private RestSandboxResultClient client;

    @BeforeEach
    void setUp() {
        properties = new SandboxClientProperties();
        RestClient http = RestClient.builder()
                .baseUrl(gateway.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(HttpClientSettings.defaults()
                        .withRedirects(HttpRedirects.DONT_FOLLOW)
                        .withTimeouts(Duration.ofMillis(500), READ_TIMEOUT)))
                .build();
        client = new RestSandboxResultClient(http, properties,
                SandboxOrganizationResolverTestSupport.serviceTokens(),
                SandboxOrganizationResolverTestSupport.resolved());
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = {"CONNECTION_RESET_BY_PEER", "EMPTY_RESPONSE",
        "MALFORMED_RESPONSE_CHUNK", "RANDOM_DATA_THEN_CLOSE"})
    void aBrokenConnectionIsReportedAsUnavailableSoTheRecordIsRetried(Fault fault) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withFault(fault)));

        assertThatThrownBy(() -> client.fetchResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
    }

    @Test
    void aGatewayThatAnswersTooSlowlyTimesOutAsUnavailableInsteadOfHanging() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withBody(VALID_BODY).withFixedDelay((int) READ_TIMEOUT.toMillis() * 4)));

        long started = System.nanoTime();

        assertThatThrownBy(() -> client.fetchResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    void aBodyThatStallsMidwayTimesOutAsUnavailable() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withBody(VALID_BODY).withChunkedDribbleDelay(4, (int) READ_TIMEOUT.toMillis() * 6)));

        assertThatThrownBy(() -> client.fetchResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = {"CONNECTION_RESET_BY_PEER", "EMPTY_RESPONSE"})
    void theNormalizedAndGradingReadsAreProtectedTheSameWay(Fault fault) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withFault(fault)));

        assertThatThrownBy(() -> client.fetchNormalizedResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
        assertThatThrownBy(() -> client.fetchGradingJobResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
    }

    @ParameterizedTest
    @EnumSource(value = HttpStatus.class,
            names = {"BAD_GATEWAY", "SERVICE_UNAVAILABLE", "GATEWAY_TIMEOUT", "INTERNAL_SERVER_ERROR",
                "TOO_MANY_REQUESTS"})
    void aTransientGatewayStatusIsUnavailableNotAFailure(HttpStatus status) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(status.value())));

        assertThatThrownBy(() -> client.fetchResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
    }

    @Test
    void aSuccessfulAnswerStillParsesOnceTheFaultsStop() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody(VALID_BODY)));

        assertThat(client.fetchResult(EXECUTION_ID)).isNotNull();
    }

    @Test
    void anOversizedAnswerIsParkedAsInvalidNotBufferedWithoutLimit() {
        properties.setMaxResponseBytes(64);
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("x".repeat(10_000))));

        assertThatThrownBy(() -> client.fetchResult(EXECUTION_ID))
                .isInstanceOf(InvalidSandboxResultException.class);
    }

    @Test
    void aTruncatedJsonBodyIsUnavailableBecauseASecondReadMayBeComplete() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json").withBody("{\"compiled\":tr")));

        assertThatThrownBy(() -> client.fetchResult(EXECUTION_ID))
                .isInstanceOf(SandboxResultUnavailableException.class);
    }
}
