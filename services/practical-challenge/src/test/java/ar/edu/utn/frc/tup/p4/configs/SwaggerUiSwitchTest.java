package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that {@code springdoc.swagger-ui.enabled=false} (the production setting) removes the Swagger UI
 * while the OpenAPI spec under the public prefix keeps answering.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "springdoc.swagger-ui.enabled=false")
class SwaggerUiSwitchTest {

    @LocalServerPort
    private int port;

    @Test
    void theSwaggerUiIsNotServedWhenItIsDisabledButTheSpecStillIs() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

        int ui = statusOf(client, "/swagger-ui.html");
        int spec = statusOf(client, "/api/practical-challenge/public/v3/api-docs");

        assertThat(ui >= 200 && ui < 400).as("GET /swagger-ui.html answered " + ui).isFalse();
        assertThat(spec).as("GET the public OpenAPI spec").isBetween(200, 299);
    }

    private int statusOf(HttpClient client, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return response.statusCode();
    }
}
