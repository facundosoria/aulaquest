package ar.edu.utn.frc.tup.p4.config;

import com.sun.net.httpserver.HttpServer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.InetSocketAddress;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Proves that the global HTTP client timeouts of {@code application.yml}
 * ({@code spring.http.clients.connect-timeout} and
 * {@code spring.http.clients.read-timeout}) actually reach the RestClient the
 * application builds: a gateway that never answers must degrade to a failed
 * call instead of blocking the caller's thread.
 */
@SpringBootTest(properties = {
        "spring.http.clients.connect-timeout=200ms",
        "spring.http.clients.read-timeout=300ms"
})
class GatewayClientTimeoutsTest {

    @Autowired
    private RestClient.Builder builder;

    @Test
    void aSlowGatewayFailsInsteadOfBlockingTheCaller() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/slow", exchange -> {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            RestClient client = builder
                    .baseUrl("http://localhost:" + server.getAddress().getPort())
                    .build();

            assertThrows(RestClientException.class,
                    () -> client.get().uri("/slow").retrieve().toBodilessEntity());
        } finally {
            server.stop(0);
        }
    }
}
