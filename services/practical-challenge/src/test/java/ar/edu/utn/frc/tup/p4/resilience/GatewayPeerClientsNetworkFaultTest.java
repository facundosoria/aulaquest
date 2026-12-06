package ar.edu.utn.frc.tup.p4.resilience;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.motor.HttpMotorAuthoringContextClient;
import ar.edu.utn.frc.tup.p4.parameters.BackofficeParameterClient;
import ar.edu.utn.frc.tup.p4.parameters.BackofficeParameterProperties;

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
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Network faults against the two read-only Gateway peers that degrade instead of failing the
 * request: the Backoffice parameter reader (fail closed with a 503) and the Motor authoring
 * context (an absent context). Neither may leak a raw I/O exception, hang past the read timeout or
 * retry a broken read more than once. The HTTP transport (Apache HttpClient 5) itself retries a
 * {@code 429} or {@code 503} once, honouring {@code Retry-After}; that is why the status cases
 * allow up to two requests and never more.
 */
class GatewayPeerClientsNetworkFaultTest {

    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final String KEY = "t05.inline.max_written_answer";

    private static final Duration READ_TIMEOUT = Duration.ofMillis(500);

    @RegisterExtension
    static WireMockExtension gateway = WireMockExtension.newInstance()
            .options(options().dynamicPort()).build();

    private BackofficeParameterClient parameters;

    private HttpMotorAuthoringContextClient motor;

    @BeforeEach
    void setUp() {
        RestClient http = RestClient.builder()
                .baseUrl(gateway.baseUrl())
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(HttpClientSettings.defaults()
                        .withRedirects(HttpRedirects.DONT_FOLLOW)
                        .withTimeouts(Duration.ofMillis(500), READ_TIMEOUT)))
                .build();
        ServiceTokenClient tokens = new ServiceTokenClient((audience, scopes, actor, organizationId) -> "tok-1");
        parameters = new BackofficeParameterClient(http, tokens, new BackofficeParameterProperties());
        motor = new HttpMotorAuthoringContextClient(http, tokens, "challenges.catalog.read");
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = {"CONNECTION_RESET_BY_PEER", "EMPTY_RESPONSE",
        "MALFORMED_RESPONSE_CHUNK", "RANDOM_DATA_THEN_CLOSE"})
    void theParameterReaderFailsClosedWith503OnABrokenConnection(Fault fault) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withFault(fault)));

        assertThatThrownBy(() -> parameters.getOrganizationInteger(ORGANIZATION, KEY, 50, 5000))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        failure -> assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
    }

    @Test
    void theParameterReaderDoesNotHangOnASlowGateway() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withBody("{}").withFixedDelay((int) READ_TIMEOUT.toMillis() * 4)));

        long started = System.nanoTime();

        assertThatThrownBy(() -> parameters.getOrganizationInteger(ORGANIZATION, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @ParameterizedTest
    @ValueSource(ints = {429, 500, 502, 503, 504})
    void theParameterReaderFailsClosedOnATransientGatewayStatusAfterAtMostOneTransportRetry(int status) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(status)));

        assertThatThrownBy(() -> parameters.getOrganizationInteger(ORGANIZATION, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class);
        assertThat(gateway.findAll(getRequestedFor(urlPathMatching(".*")))).hasSizeBetween(1, 2);
    }

    @Test
    void theParameterReaderRecoversAsSoonAsTheGatewayAnswersAgain() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withFault(Fault.EMPTY_RESPONSE)));
        assertThatThrownBy(() -> parameters.getOrganizationInteger(ORGANIZATION, KEY, 50, 5000))
                .isInstanceOf(ResponseStatusException.class);

        gateway.resetAll();
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withHeader("Content-Type", "application/json")
                .withBody("{\"key\":\"" + KEY + "\",\"value\":700,\"version\":3,\"value_type\":\"INTEGER\"}")));

        assertThat(parameters.getOrganizationInteger(ORGANIZATION, KEY, 50, 5000)).isEqualTo(700);
    }

    @ParameterizedTest
    @EnumSource(value = Fault.class, names = {"CONNECTION_RESET_BY_PEER", "EMPTY_RESPONSE",
        "MALFORMED_RESPONSE_CHUNK", "RANDOM_DATA_THEN_CLOSE"})
    void theMotorContextIsAbsentOnABrokenConnection(Fault fault) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withFault(fault)));

        assertThat(motor.fetch("challenge-1", ORGANIZATION)).isEmpty();
    }

    @Test
    void theMotorContextDoesNotHangOnASlowGateway() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(200)
                .withBody("{}").withFixedDelay((int) READ_TIMEOUT.toMillis() * 4)));

        long started = System.nanoTime();

        assertThat(motor.fetch("challenge-1", ORGANIZATION)).isEmpty();
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @ParameterizedTest
    @ValueSource(ints = {404, 429, 500, 502, 503, 504})
    void theMotorContextIsAbsentOnAnyNonSuccessStatusAfterAtMostOneTransportRetry(int status) {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(status)));

        assertThat(motor.fetch("challenge-1", ORGANIZATION)).isEmpty();
        assertThat(gateway.findAll(getRequestedFor(urlPathMatching(".*")))).hasSizeBetween(1, 2);
    }

    @Test
    void anUnauthorizedAnswerIsRetriedExactlyOnceWithAFreshToken() {
        gateway.stubFor(get(urlPathMatching(".*")).willReturn(aResponse().withStatus(401)));

        assertThat(motor.fetch("challenge-1", ORGANIZATION)).isEmpty();
        assertThat(gateway.findAll(getRequestedFor(urlPathMatching(".*")))).hasSize(2);
    }
}
