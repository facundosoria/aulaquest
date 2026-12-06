package ar.edu.utn.frc.tup.p4.community.shared.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.community.integration.courses.CourseClient;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Real sockets against a local server: the builder timeouts must cut a hung peer. */
class HttpClientTimeoutTest {

    private static final Duration CONNECT = Duration.ofSeconds(1);
    private static final Duration READ = Duration.ofMillis(300);
    private static final long SLOW_MS = 2_000;
    private static final long BOUND_MS = 1_500;

    private final HttpClientConfig config = new HttpClientConfig();
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        final var authentication = UsernamePasswordAuthenticationToken.authenticated(
                GatewayPrincipal.person(UUID.randomUUID(), TestOrganizations.ORGANIZATION_ID, Set.of()), null, List.of());
        final var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final HttpHandler hang = exchange -> {
            try {
                Thread.sleep(SLOW_MS);
            } catch (final InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        };
        server.createContext("/slow", hang);
        server.createContext("/api/course", hang);
        server.createContext("/fast", exchange -> {
            final byte[] body = exchange.getRequestHeaders().getFirst("X-Request-Id")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    private RestClient gatewayClient() {
        return config.gatewayRestClient(config.restClientBuilder(CONNECT, READ), baseUrl);
    }

    @Test
    void failsWithResourceAccessExceptionWhenThePeerDoesNotAnswerInTime() {
        final RestClient client = gatewayClient();
        final long start = System.nanoTime();

        assertThatThrownBy(() -> client.get().uri("/slow").retrieve().toBodilessEntity())
                .isInstanceOf(ResourceAccessException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - start).toMillis()).isLessThan(BOUND_MS);
    }

    @Test
    void answersNormallyAndStillPropagatesHeadersWhenThePeerIsFast() {
        final MockHttpServletRequest incoming = new MockHttpServletRequest();
        incoming.addHeader("X-Request-Id", "req-42");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(incoming));

        final String body = gatewayClient().get().uri("/fast").retrieve().body(String.class);

        assertThat(body).isEqualTo("req-42");
    }

    @Test
    void courseClientDegradesToServiceUnavailableWhenCourseHangs() {
        final ServiceTokenProvider tokens = mock(ServiceTokenProvider.class);
        when(tokens.token("course-service", List.of("course.enrollment.read"), null,
                TestOrganizations.ORGANIZATION_ID)).thenReturn("jwt");
        final CourseClient courses = new CourseClient(gatewayClient(), tokens, Duration.ofMinutes(1));

        final long start = System.nanoTime();

        assertThatThrownBy(() -> courses.getMembership(UUID.randomUUID(), UUID.randomUUID()))
                .isInstanceOfSatisfying(CommunityException.class,
                        e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));

        assertThat(Duration.ofNanos(System.nanoTime() - start).toMillis()).isLessThan(BOUND_MS);
    }
}
