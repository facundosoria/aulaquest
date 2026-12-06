package com.utn.tpi.roadmap.clients;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Fábrica común de los clientes salientes. Corre contra un servidor HTTP real
 * porque ni los timeouts ni la reutilización de conexiones se ven con un mock.
 */
class ClientHttpTimeoutsTest {

    /** Timeout de lectura de los escenarios que esperan un corte. */
    private static final Duration READ_TIMEOUT = Duration.ofMillis(200);

    /** Demora del servidor: bastante mayor que el timeout de lectura. */
    private static final long SERVER_DELAY_MILLIS = 2_000;

    /** Tiempo máximo para considerar que el corte fue por el timeout. */
    private static final Duration CUT_MARGIN = Duration.ofMillis(1_500);

    /** Servidor local del escenario. */
    private HttpServer server;

    /** Hilos del servidor, para atender pedidos que quedan demorados. */
    private ExecutorService serverThreads;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        serverThreads.shutdownNow();
    }

    private RestClient client(Duration readTimeout) {
        return RestClient.builder()
                .baseUrl("http://127.0.0.1:" + server.getAddress().getPort())
                .requestFactory(ClientHttpTimeouts.requestFactory(readTimeout))
                .build();
    }

    private void respondWith(HttpHandler handler) {
        server.createContext("/test", handler);
    }

    private static void reply(HttpExchange exchange, int status, String body) throws IOException {
        exchange.getRequestBody().readAllBytes();
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            try (OutputStream response = exchange.getResponseBody()) {
                response.write(bytes);
            }
        }
        exchange.close();
    }

    private static void pause() {
        try {
            Thread.sleep(SERVER_DELAY_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Nested
    @DisplayName("timeouts")
    class Timeouts {

        @Test
        @DisplayName("corta si el servidor demora la respuesta")
        void cutsWhenTheResponseIsSlow() {
            respondWith(exchange -> {
                pause();
                reply(exchange, 200, "tarde");
            });
            long start = System.nanoTime();

            assertThatExceptionOfType(ResourceAccessException.class)
                    .isThrownBy(() -> client(READ_TIMEOUT).get().uri("/test").retrieve().body(String.class));

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(CUT_MARGIN);
        }

        @Test
        @DisplayName("corta si el servidor manda los headers y demora el cuerpo")
        void cutsWhenTheBodyIsSlow() {
            respondWith(exchange -> {
                exchange.sendResponseHeaders(200, 10);
                exchange.getResponseBody().write('x');
                exchange.getResponseBody().flush();
                pause();
                exchange.close();
            });
            long start = System.nanoTime();

            assertThatExceptionOfType(RestClientException.class)
                    .isThrownBy(() -> client(READ_TIMEOUT).get().uri("/test").retrieve().body(String.class));

            assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(CUT_MARGIN);
        }

        @Test
        @DisplayName("cada cliente conserva su timeout de lectura")
        void eachFactoryKeepsItsReadTimeout() {
            JdkClientHttpRequestFactory factory = ClientHttpTimeouts.requestFactory(Duration.ofSeconds(3));

            assertThat(ReflectionTestUtils.getField(factory, "readTimeout")).isEqualTo(Duration.ofSeconds(3));
        }

        @Test
        @DisplayName("la conexión tiene un tope propio de 1 s")
        void connectTimeoutIsOneSecond() {
            assertThat(httpClientOf(ClientHttpTimeouts.requestFactory(READ_TIMEOUT)).connectTimeout())
                    .contains(Duration.ofSeconds(1));
        }
    }

    @Nested
    @DisplayName("conexiones")
    class Connections {

        @Test
        @DisplayName("todos los clientes comparten un mismo HttpClient")
        void factoriesShareOneHttpClient() {
            assertThat(httpClientOf(ClientHttpTimeouts.requestFactory(Duration.ofSeconds(1))))
                    .isSameAs(httpClientOf(ClientHttpTimeouts.requestFactory(Duration.ofSeconds(2))));
        }

        @Test
        @DisplayName("dos pedidos seguidos reutilizan la conexión")
        void reusesTheConnection() {
            Set<Integer> remotePorts = ConcurrentHashMap.newKeySet();
            respondWith(exchange -> {
                remotePorts.add(exchange.getRemoteAddress().getPort());
                reply(exchange, 200, "ok");
            });
            RestClient client = client(Duration.ofSeconds(2));

            client.get().uri("/test").retrieve().body(String.class);
            client.get().uri("/test").retrieve().body(String.class);

            assertThat(remotePorts).hasSize(1);
        }

        @Test
        @DisplayName("habla HTTP/1.1 sin pedir el upgrade a HTTP/2")
        void usesHttp11WithoutUpgrade() {
            AtomicReference<String> protocol = new AtomicReference<>();
            AtomicReference<String> upgrade = new AtomicReference<>();
            respondWith(exchange -> {
                protocol.set(exchange.getProtocol());
                upgrade.set(exchange.getRequestHeaders().getFirst("Upgrade"));
                reply(exchange, 200, "ok");
            });

            client(Duration.ofSeconds(2)).get().uri("/test").retrieve().body(String.class);

            assertThat(protocol).hasValue("HTTP/1.1");
            assertThat(upgrade).hasValue(null);
        }

        @Test
        @DisplayName("no sigue redirecciones: el token técnico no viaja a otro destino")
        void doesNotFollowRedirects() {
            respondWith(exchange -> {
                exchange.getResponseHeaders().add("Location", "/otro");
                reply(exchange, 302, "");
            });

            ResponseEntity<Void> response = client(Duration.ofSeconds(2)).get().uri("/test")
                    .retrieve().toBodilessEntity();

            assertThat(response.getStatusCode().value()).isEqualTo(302);
        }
    }

    private static HttpClient httpClientOf(JdkClientHttpRequestFactory factory) {
        return (HttpClient) ReflectionTestUtils.getField(factory, "httpClient");
    }
}
