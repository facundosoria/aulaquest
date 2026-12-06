package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayAccountingEquipSummaryClient;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Proves that the Accounting client keeps the {@code gatewayRestClient}
 * interceptor after replacing its request factory with the timeout-bounded
 * one (US-6268 T01 review): {@code traceparent} and {@code X-Request-Id}
 * still reach the Gateway, next to the Bearer added by the Accounting token
 * interceptor appended after it (US-5193 T09).
 */
class GatewayAccountingTracePropagationTest {

    private HttpServer server;

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("traceparent and X-Request-Id of the incoming request are forwarded to Accounting")
    void forwardsTraceHeaders() throws IOException {
        AtomicReference<String> traceparent = new AtomicReference<>();
        AtomicReference<String> requestId = new AtomicReference<>();
        AtomicReference<String> authorization = new AtomicReference<>();
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            traceparent.set(exchange.getRequestHeaders().getFirst("traceparent"));
            requestId.set(exchange.getRequestHeaders().getFirst(IdentityHeaders.REQUEST_ID));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body = "{\"currentLives\":1,\"reservedLives\":0}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();

        MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("traceparent", "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        incoming.addHeader(IdentityHeaders.REQUEST_ID, "req-6268");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        HttpClientConfig config = new HttpClientConfig();
        RestClient gateway = config.gatewayRestClient(config.restClientBuilder(),
                "http://localhost:" + server.getAddress().getPort());
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(TokenStubs.token(provider, ServiceTokenProperties.DEFAULT_ACCOUNTING_AUDIENCE,
                ServiceTokenProperties.DEFAULT_ACCOUNTING_SCOPE)).thenReturn("svc-token");
        ServiceTokenProperties tokenProperties = new ServiceTokenProperties();
        ClientHttpRequestInterceptor tokenInterceptor =
                new ServiceTokenConfig().accountingServiceTokenInterceptor(provider, tokenProperties);

        new GatewayAccountingEquipSummaryClient(gateway, new AccountingClientProperties(), tokenInterceptor)
                .getEquipSummary("COURSE_PROG4_2026", "usr-1");

        assertThat(traceparent.get()).isEqualTo("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01");
        assertThat(requestId.get()).isEqualTo("req-6268");
        assertThat(authorization.get()).isEqualTo("Bearer svc-token");
    }
}
