package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Same rules as {@link ActuatorSecurityTest}, on real servers laid out like the platform:
 * Actuator on its own management port, never on the application port.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "management.endpoints.web.exposure.include=health,info,prometheus,env"})
class ActuatorManagementPortTest {

    @LocalServerPort
    private int appPort;

    @LocalManagementPort
    private int managementPort;

    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void theManagementPortOpensOnlyTheProbesAndTheScrape() throws Exception {
        assertEquals(200, statusOf(managementPort, "/actuator/health"));
        assertEquals(200, statusOf(managementPort, "/actuator/prometheus"));
        assertEquals(403, statusOf(managementPort, "/actuator/env"));
    }

    @Test
    void theApplicationPortServesNoActuator() throws Exception {
        assertEquals(401, statusOf(appPort, "/actuator/health"));
        assertEquals(401, statusOf(appPort, "/actuator/env"));
    }

    private int statusOf(int port, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
