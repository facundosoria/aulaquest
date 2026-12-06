package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + "/v3/api-docs");
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertNotNull(response.body());

        JsonNode document = objectMapper.readTree(response.body());
        JsonNode securitySchemes = document.path("components").path("securitySchemes");
        assertEquals("fu_at", securitySchemes.path("CookieAuth").path("name").asText());
        assertEquals("X-Principal-Type",
                securitySchemes.path("GatewayPrincipalType").path("name").asText());
        assertEquals("X-User-Id",
                securitySchemes.path("GatewayUserId").path("name").asText());
        assertEquals("X-User-Roles",
                securitySchemes.path("GatewayUserRoles").path("name").asText());
        assertEquals("X-Service-Id",
                securitySchemes.path("GatewayServiceId").path("name").asText());
        assertEquals("X-Service-Scopes",
                securitySchemes.path("GatewayServiceScopes").path("name").asText());

        JsonNode callbackResponses = document
                .path("paths")
                .path("/api/course/public/course-cohorts/git/installations/github/callback")
                .path("get")
                .path("responses");
        assertEquals(1, callbackResponses.size(), "callback must advertise only the 302 redirect");
        assertTrue(callbackResponses.has("302"), "callback must advertise a 302 response");
        assertTrue(callbackResponses.path("302").path("headers").has("Location"),
                "callback 302 must document the Location header");

        JsonNode schemas = document.path("components").path("schemas");
        JsonNode attendance = schemas.path("CohortAttendanceTotalsDto").path("properties");
        for (String field : new String[] {"minimum_percent", "max_absences", "taken_today"}) {
            assertTrue(hasNullType(attendance.path(field)), field + " must be nullable");
        }
        assertFalse(hasNullType(attendance.path("classes_given")),
                "classes_given must stay non-nullable");
        JsonNode buckets = schemas.path("CohortSummaryDto").path("properties")
                .path("last_connection_buckets").path("anyOf");
        assertTrue(buckets.isArray() && hasNullType(buckets.path(1)),
                "a nullable reference must be an anyOf with a null schema");

        Path specs = Paths.get("docs/api_doc");
        Files.createDirectories(specs);
        Files.writeString(specs.resolve("swagger.json"), response.body());
    }

    private static boolean hasNullType(JsonNode schema) {
        JsonNode type = schema.path("type");
        if (type.isArray()) {
            for (JsonNode item : type) {
                if ("null".equals(item.asText())) {
                    return true;
                }
            }
            return false;
        }
        return "null".equals(type.asText());
    }
}
