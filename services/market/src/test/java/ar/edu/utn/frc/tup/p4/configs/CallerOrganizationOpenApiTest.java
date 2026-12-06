package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The organization of the caller is a gateway header, not a query parameter: the OpenAPI document
 * must say so for every route that reads it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("OpenAPI: the caller organization is the X-Organization-Id header")
class CallerOrganizationOpenApiTest {

    private static final String PUBLISH_PATH = "/api/market/courses/{courseId}/catalog/manage";

    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a route that reads the organization documents the required header")
    void publishRouteDocumentsTheHeader() throws IOException, InterruptedException {
        JsonNode parameters = document().path("paths").path(PUBLISH_PATH).path("post").path("parameters");

        List<String> headers = new ArrayList<>();
        parameters.forEach(parameter -> {
            if ("header".equals(parameter.path("in").asText())) {
                headers.add(parameter.path("name").asText());
                if (IdentityHeaders.ORGANIZATION_ID.equals(parameter.path("name").asText())) {
                    assertThat(parameter.path("required").asBoolean()).isTrue();
                    assertThat(parameter.path("schema").path("format").asText()).isEqualTo("uuid");
                }
            }
        });
        assertThat(headers).contains(IdentityHeaders.ORGANIZATION_ID);
    }

    @Test
    @DisplayName("no route documents the organization as a query parameter")
    void organizationIsNeverAQueryParameter() throws IOException, InterruptedException {
        List<String> offenders = new ArrayList<>();
        document().path("paths").fields().forEachRemaining(path -> path.getValue().fields().forEachRemaining(
                operation -> operation.getValue().path("parameters").forEach(parameter -> {
                    String name = parameter.path("name").asText();
                    if ("query".equals(parameter.path("in").asText())
                            && (name.equals("organizationId") || name.equals("organization_id"))) {
                        offenders.add(operation.getKey() + " " + path.getKey());
                    }
                })));

        assertThat(offenders).isEmpty();
    }

    private JsonNode document() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(
                "http://localhost:" + port + "/api/market/v3/api-docs")).GET().build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return new ObjectMapper().readTree(client.send(request, HttpResponse.BodyHandlers.ofString()).body());
        }
    }
}
