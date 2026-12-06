package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.RequestLogFilter;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.tracing.Span;
import io.micrometer.tracing.Tracer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU23: la llamada a Cursos, hecha con los beans reales y pasando por el breaker, sigue llevando la
 * correlacion de la request que entro.
 *
 * <p>Es la razon por la que el breaker es Resilience4j directo y no el starter de Spring Cloud: ese
 * corre la llamada en otro hilo, y el {@code X-Request-Id} vive en el MDC, que es por hilo. Si alguien
 * cambia la forma de ejecutar la llamada y la saca del hilo de la request, este test falla.</p>
 *
 * <p>El "gateway" es un servidor HTTP local del test, con una ruta propia que no representa ningun
 * endpoint real de Cursos: solo guarda los headers que le llegan.</p>
 */
@SpringBootTest
class CoursesCallCorrelationTest {

    private static HttpServer server;

    /** Headers de la ultima llamada que recibio el servidor. */
    private static final AtomicReference<String> RECEIVED_REQUEST_ID = new AtomicReference<>();
    private static final AtomicReference<String> RECEIVED_TRACEPARENT = new AtomicReference<>();

    @Autowired
    @Qualifier("coursesRestClient")
    private RestClient client;

    @Autowired
    private CoursesCallGuard guard;

    @Autowired
    private Tracer tracer;

    @DynamicPropertySource
    static void pointTheClientToTheLocalServer(final DynamicPropertyRegistry registry) {
        registry.add("app.clients.courses.gateway-url",
                () -> "http://127.0.0.1:" + server().getAddress().getPort());
    }

    private static synchronized HttpServer server() {
        if (server == null) {
            try {
                server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
            server.createContext("/echo", exchange -> {
                RECEIVED_REQUEST_ID.set(exchange.getRequestHeaders().getFirst(IdentityHeaders.REQUEST_ID));
                RECEIVED_TRACEPARENT.set(exchange.getRequestHeaders().getFirst("traceparent"));
                final byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(body);
                }
            });
            server.start();
        }
        return server;
    }

    @AfterAll
    static void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @BeforeEach
    void forgetPreviousCalls() {
        RECEIVED_REQUEST_ID.set(null);
        RECEIVED_TRACEPARENT.set(null);
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("HU23: la llamada a Cursos, a traves del breaker, lleva el X-Request-Id de la request que entro")
    void callThroughTheBreakerCarriesTheIncomingRequestId() {
        MDC.put(RequestLogFilter.MDC_REQUEST_ID, "pedido-hu23-123");

        guard.call(() -> client.get().uri("/echo").retrieve().body(String.class));

        assertEquals("pedido-hu23-123", RECEIVED_REQUEST_ID.get());
    }

    @Test
    @DisplayName("HU23: la llamada a Cursos continua la traza de la request con un span propio")
    void callThroughTheBreakerContinuesTheTrace() {
        final Span current = tracer.nextSpan().name("request-entrante").start();
        final String traceId = current.context().traceId();

        try (Tracer.SpanInScope ignored = tracer.withSpan(current)) {
            guard.call(() -> client.get().uri("/echo").retrieve().body(String.class));
        } finally {
            current.end();
        }

        final String traceparent = RECEIVED_TRACEPARENT.get();
        assertNotNull(traceparent, "la llamada tiene que llevar traceparent");
        assertTrue(traceparent.startsWith("00-" + traceId + "-"), traceparent);
    }
}
