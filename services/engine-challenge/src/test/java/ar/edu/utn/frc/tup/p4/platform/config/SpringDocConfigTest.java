package ar.edu.utn.frc.tup.p4.platform.config;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + "/v3/api-docs");
        HttpRequest request = HttpRequest.newBuilder(uri)
                .header("X-Principal-Type", "user")
                .header("X-User-Id", "00000000-0000-0000-0000-000000000001")
                .header("X-User-Roles", "STUDENT")
                .header("X-Organization-Id", TestOrganizations.TEST_ORGANIZATION_ID)
                .GET()
                .build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertNotNull(response.body());

        Path specs = Paths.get("docs/api_doc");
        Files.createDirectories(specs);
        Files.writeString(specs.resolve("swagger.json"), response.body());

        JsonNode root = new ObjectMapper().readTree(response.body());
        JsonNode properties = root.path("components").path("schemas")
                .path("AttemptRectificationSummaryResponse").path("properties");
        assertTrue(properties.has("required_minimums_met"),
                "AttemptRectificationSummaryResponse must expose snake_case required_minimums_met");
        assertFalse(properties.has("requiredMinimumsMet"),
                "AttemptRectificationSummaryResponse must not expose camelCase requiredMinimumsMet");
        JsonNode typeNode = properties.path("required_minimums_met").path("type");
        assertTrue(typeNode.isArray(), "OpenAPI 3.1 nullable boolean must declare an array of types");
        List<String> declaredTypes = new ArrayList<>();
        typeNode.forEach(item -> declaredTypes.add(item.asText()));
        assertTrue(declaredTypes.contains("boolean") && declaredTypes.contains("null"),
                "required_minimums_met must allow boolean and null, got: " + declaredTypes);
    }
}
