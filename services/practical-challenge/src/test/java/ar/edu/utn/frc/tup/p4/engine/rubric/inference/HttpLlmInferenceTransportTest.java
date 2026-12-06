package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.config.PersistedOrganizationLookup;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class HttpLlmInferenceTransportTest {
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-4333-8333-333333333333");

    private static PersistedOrganizationLookup owner() {
        var lookup = mock(PersistedOrganizationLookup.class);
        when(lookup.ofCohort("cohort")).thenReturn(Optional.of(ORGANIZATION));
        return lookup;
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsExactUtf8ThroughGatewayWithoutForgingIdentityHeaders() throws Exception {
        var requestBody = new AtomicReference<byte[]>();
        var headers = new AtomicReference<com.sun.net.httpserver.Headers>();
        var path = new AtomicReference<String>();
        var query = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/llm", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            query.set(exchange.getRequestURI().getQuery());
            headers.set(exchange.getRequestHeaders());
            requestBody.set(exchange.getRequestBody().readAllBytes());
            byte[] response = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(202, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            ObjectProvider<ServiceTokenProvider> provider = mock(ObjectProvider.class);
            when(provider.getIfAvailable()).thenReturn(organizationId -> "Bearer test-service-token");
            var transport = new HttpLlmInferenceTransport(new LlmInferenceTransportProperties(
                    "http://127.0.0.1:" + server.getAddress().getPort() + "/api/llm", "practice-service", Duration.ofSeconds(2)), provider, owner());
            UUID id = UUID.randomUUID();
            String body = "{\"instructions\":\"Unicode: ñ 漢字\"}";
            assertThat(transport.post("cohort", id, body).status()).isEqualTo(202);
            assertThat(requestBody.get()).isEqualTo(body.getBytes(StandardCharsets.UTF_8));
            assertThat(path.get()).isEqualTo("/api/llm/v1/courses/cohort/inferences");
            assertThat(query.get()).isEqualTo("organization_id=" + ORGANIZATION);
            assertThat(headers.get().getFirst("Authorization")).isEqualTo("Bearer test-service-token");
            assertThat(headers.get().getFirst("Idempotency-Key")).isEqualTo(id.toString());
            assertThat(headers.get().getFirst("traceparent")).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
            for (String header : new String[]{"X-Service-Id", "X-Service-Scopes", "X-Principal-Type"}) {
                assertThat(headers.get().getFirst(header)).isNull();
            }
            transport.get("cohort", id);
            assertThat(path.get()).endsWith("/inferences/" + id);
            assertThat(query.get()).isEqualTo("organization_id=" + ORGANIZATION);
            transport.cancel("cohort", id);
            assertThat(path.get()).endsWith("/inferences/" + id + "/cancellation");
            assertThat(query.get()).isEqualTo("organization_id=" + ORGANIZATION);
        } finally {
            server.stop(0);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void missingCredentialsFailBeforeAnyHttpCall() {
        ObjectProvider<ServiceTokenProvider> provider = mock(ObjectProvider.class);
        var transport = new HttpLlmInferenceTransport(new LlmInferenceTransportProperties(
                "http://127.0.0.1:1", "practice-service", Duration.ofMillis(50)), provider, owner());
        assertThatThrownBy(() -> transport.get("cohort", UUID.randomUUID())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCohortWithoutAConsistentPersistedOwnerFailsBeforeAnyHttpCall() {
        ObjectProvider<ServiceTokenProvider> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(organizationId -> "Bearer test-service-token");
        var lookup = mock(PersistedOrganizationLookup.class);
        when(lookup.ofCohort("unknown")).thenReturn(Optional.empty());
        var transport = new HttpLlmInferenceTransport(new LlmInferenceTransportProperties(
                "http://127.0.0.1:1", "practice-service", Duration.ofMillis(50)), provider, lookup);
        UUID id = UUID.randomUUID();

        assertThatThrownBy(() -> transport.post("unknown", id, "{}")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("persisted organization");
        assertThatThrownBy(() -> transport.get("unknown", id)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> transport.cancel("unknown", id)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void obtainsARefreshingServiceTokenWhenNoOverrideIsConfigured() {
        var tokens = mock(ServiceTokenClient.class);
        when(tokens.tokenForGatewayPeer("llm-service", "llm.inference.invoke", ORGANIZATION)).thenReturn("fresh-token");
        assertThat(new ConfiguredServiceTokenProvider(tokens).authorizationHeader(ORGANIZATION))
                .isEqualTo("Bearer fresh-token");
    }
}
