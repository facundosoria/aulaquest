package com.utn.tpi.roadmap.clients.auth;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilience;
import com.utn.tpi.roadmap.clients.resilience.OutboundResilienceProperties;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * The provider against a real HTTP issuer: a mock would not show whether an open breaker
 * really avoids the call.
 */
class ServiceTokenConfigTest {

    /** Calls the breaker evaluates before deciding. */
    private static final int WINDOW = 4;

    /** Long enough for the circuit to stay open during a test. */
    private static final Duration OPEN_WAIT = Duration.ofMinutes(1);

    /** Audience of the requested tokens. */
    private static final String AUDIENCE = "course-service";

    /** Scopes of the requested tokens. */
    private static final List<String> SCOPES = List.of("course.enrollment.read");

    /** Organization of the requested tokens. */
    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    /** Token answered by the issuer: the provider reads its expiry from the payload. */
    private static final String TOKEN = signedToken();

    /** Local token issuer. */
    private HttpServer issuer;

    /** Requests that reached the issuer. */
    private final AtomicInteger hits = new AtomicInteger();

    /** Status answered by the issuer. */
    private final AtomicInteger status = new AtomicInteger(200);

    /** Metrics of the scenario. */
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

    /** Protection built as in production. */
    private OutboundResilience resilience;

    @BeforeEach
    void startIssuer() throws IOException {
        issuer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        issuer.createContext("/token", this::answer);
        issuer.start();
        resilience = new OutboundResilience(new OutboundResilienceProperties(WINDOW, WINDOW, 50, OPEN_WAIT, 1,
                Duration.ofMillis(1)), meters);
    }

    @AfterEach
    void stopIssuer() {
        issuer.stop(0);
    }

    @Test
    void blankCredentialsMakeTheTokenUnavailableInsteadOfFailingTheBoot() {
        ServiceTokenProvider provider = provider(properties(tokenUrl(), "", ""));

        assertThatExceptionOfType(ServiceTokenUnavailableException.class).isThrownBy(this.request(provider));
        assertThat(hits).hasValue(0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"client", "   "})
    void aSecretOrIdThatIsNotCompleteCountsAsNotConfigured(String clientId) {
        ServiceTokenProvider provider = provider(properties(tokenUrl(), clientId, " "));

        assertThatExceptionOfType(ServiceTokenUnavailableException.class).isThrownBy(this.request(provider));
        assertThat(hits).hasValue(0);
    }

    @ParameterizedTest
    @EnumSource(value = AuthzProperties.Mode.class, names = {"SHADOW", "ON"})
    void aPermissionModeWithoutCredentialsRefusesToStart(AuthzProperties.Mode mode) {
        AuthzProperties properties = properties(tokenUrl(), "", "");
        properties.setMode(mode);

        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> provider(properties));
    }

    @Test
    void configuredCredentialsRequestTheTokenFromTheIssuerAndCacheIt() {
        ServiceTokenProvider provider = provider(properties(tokenUrl(), "roadmap-service", "test-value"));

        String first = provider.token(AUDIENCE, SCOPES, null, ORGANIZATION_ID);
        String second = provider.token(AUDIENCE, SCOPES, null, ORGANIZATION_ID);

        assertThat(first).isEqualTo(second).isEqualTo(TOKEN);
        assertThat(hits).hasValue(1);
    }

    @Test
    void theAuthBreakerStopsCallingAFailingIssuer() {
        status.set(503);
        ServiceTokenProvider provider = provider(properties(tokenUrl(), "roadmap-service", "test-value"));

        for (int call = 0; call < WINDOW + 3; call++) {
            assertThatExceptionOfType(ServiceTokenUnavailableException.class).isThrownBy(this.request(provider));
        }

        assertThat(hits).hasValue(WINDOW);
    }

    private org.assertj.core.api.ThrowableAssert.ThrowingCallable request(ServiceTokenProvider provider) {
        return () -> provider.token(AUDIENCE, SCOPES, null, ORGANIZATION_ID);
    }

    private ServiceTokenProvider provider(AuthzProperties properties) {
        return new ServiceTokenConfig().serviceTokenProvider(properties, RestClient.builder(), resilience, meters);
    }

    private static AuthzProperties properties(String url, String clientId, String clientSecret) {
        AuthzProperties properties = new AuthzProperties();
        properties.getServiceToken().setUrl(url);
        properties.getServiceToken().setClientId(clientId);
        properties.getServiceToken().setClientSecret(clientSecret);
        return properties;
    }

    private String tokenUrl() {
        return "http://127.0.0.1:" + issuer.getAddress().getPort() + "/token";
    }

    private void answer(HttpExchange exchange) throws IOException {
        hits.incrementAndGet();
        exchange.getRequestBody().readAllBytes();
        byte[] body = ("{\"access_token\":\"" + TOKEN + "\"}").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(status.get(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private static String signedToken() {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        long expiration = Instant.now().plus(Duration.ofHours(1)).getEpochSecond();
        return encoder.encodeToString("{}".getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(("{\"exp\":" + expiration + "}").getBytes(StandardCharsets.UTF_8)) + ".sig";
    }
}
