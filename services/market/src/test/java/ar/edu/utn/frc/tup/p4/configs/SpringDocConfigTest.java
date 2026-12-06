package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpResponse<String> response = get("/api/market/v3/api-docs");

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertNotNull(response.body());
        assertTrue(response.body().contains("\"openapi\""), "the body is not an OpenAPI document");
    }

    @Test
    void swaggerUiIsPubliclyReachableUnderGatewayPrefix() throws IOException, InterruptedException {
        HttpResponse<String> response = get("/api/market/swagger-ui.html");

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 400,
                "unexpected status " + response.statusCode());
    }

    @Test
    void legacyDocumentationPathIsNoLongerServed() throws IOException, InterruptedException {
        HttpResponse<String> response = get("/v3/api-docs");

        assertTrue(response.statusCode() < 200 || response.statusCode() >= 300,
                "legacy path still served with status " + response.statusCode());
    }

    private HttpResponse<String> get(String path) throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + path);
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
