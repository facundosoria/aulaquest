package com.utn.tpi.roadmap;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();
        URI uri = URI.create("http://localhost:" + this.port + "/v3/api-docs");
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertNotNull(response.body());

        DocumentContext document = JsonPath.parse(response.body());
        assertTrue(document.<String>read("$.openapi").startsWith("3."));
        assertEquals("roadmap-service", document.read("$.info.title"));
        assertEquals("1.0.0-SNAPSHOT", document.read("$.info.version"));

        Map<String, Object> paths = document.read("$.paths");
        assertTrue(paths.containsKey("/api/roadmap/courses/{courseId}"));
        assertFalse(paths.containsKey("/api/roadmap/nodes/{nodeId}/prerequisite-mode"));
        Map<?, ?> hiddenTypes = (Map<?, ?>) paths.get("/api/roadmap/roadmaps/{roadmapId}/hidden-relation-types");
        assertNotNull(hiddenTypes);
        assertFalse(hiddenTypes.containsKey("get"));
        assertTrue(hiddenTypes.containsKey("put"));
        assertTrue(paths.containsKey(
                "/api/roadmap/courses/{courseId}/students/{studentId}/nodes/{nodeId}/eligibility"));
        // HU-48, T-31.5: pre-chequeo del alumno con su JWT.
        assertTrue(paths.containsKey("/api/roadmap/courses/{courseId}/nodes/{nodeId}/eligibility"));
        assertFalse(paths.containsKey("/ping"));

        Map<String, Object> sectionProperties = document.read(
                "$.components.schemas.SectionRequest.properties");
        Map<String, Object> nodeProperties = document.read(
                "$.components.schemas.NodeResponse.properties");
        Map<String, Object> nodePatchProperties = document.read(
                "$.components.schemas.NodePatch.properties");
        assertFalse(sectionProperties.containsKey("xpThreshold"));
        assertTrue(nodeProperties.containsKey("section_id"));
        assertTrue(nodeProperties.containsKey("prerequisite_mode"));
        assertTrue(nodeProperties.containsKey("allowed_retries"));
        assertTrue(nodePatchProperties.containsKey("allowed_retries"));

        // #432: un ítem por tiempo viaja con las cargas en null y uno por cargas, con el vencimiento en null.
        Map<String, Map<String, Object>> itemProperties = document.read(
                "$.components.schemas.InventoryItemView.properties");
        for (String nullableInteger : List.of("max_charges", "remaining_uses", "duration_minutes")) {
            assertEquals(List.of("integer", "null"), itemProperties.get(nullableInteger).get("type"),
                    nullableInteger);
        }
        assertEquals(List.of("string", "null"), itemProperties.get("expires_at").get("type"));
        assertEquals("date-time", itemProperties.get("expires_at").get("format"));

        Map<String, Object> gateProperties = document.read(
                "$.components.schemas.GateEligibilityResponse.properties");
        assertTrue(gateProperties.containsKey("eligible"));
        assertTrue(gateProperties.containsKey("reason"));
        assertTrue(gateProperties.containsKey("course_cohort_id"));
        @SuppressWarnings("unchecked")
        Map<String, Object> cohortProperty = (Map<String, Object>) gateProperties.get("course_cohort_id");
        assertEquals("string", cohortProperty.get("type"));
        assertEquals("uuid", cohortProperty.get("format"));
        List<String> reasons = document.read(
                "$.components.schemas.GateEligibilityResponse.properties.reason.enum");
        assertEquals(List.of("not_enrolled", "course_archived", "content_not_read",
                "prerequisite_pending", "unit_prerequisite_pending", "no_lives", "group_restricted",
                "date_restricted", "lives_available", "origin_unavailable", "challenge_unavailable"), reasons);
        assertTrue(nodeProperties.containsKey("challenge_unavailable"));

        // Gate v1.13: el nodo viaja con sus overrides de IA e ítems y el intento sin
        // vidas se llama LLM.
        Map<String, Object> parameters = document.read(
                "$.components.schemas.CustomChallengeParameters.properties");
        assertTrue(parameters.containsKey("uses_ai"));
        assertTrue(parameters.containsKey("ai_roles"));
        assertTrue(parameters.containsKey("items_allowed"));
        assertEquals(List.of("NORMAL", "LIVES", "LLM", "EXAM"), document.read(
                "$.components.schemas.GateEligibilityResponse.properties.attempt_type.enum"));

        String gatePath = "$.paths['/api/roadmap/courses/{courseId}/students/{studentId}"
                + "/nodes/{nodeId}/eligibility'].get.responses";
        assertEquals("#/components/schemas/GateEligibilityEnvelope",
                document.read(gatePath + "['200'].content['application/json'].schema.$ref"));
        // Gate v1.4 (T-31.1): un origen caído es un 200 con origin_unavailable, ya no un 503.
        Map<String, Object> gateResponses = document.read(gatePath);
        assertFalse(gateResponses.containsKey("503"));
        assertEquals("#/components/schemas/ProblemDetail",
                document.read(gatePath + "['502'].content['application/problem+json'].schema.$ref"));

        Map<String, Object> codeProperty = document.read(
                "$.components.schemas.ProblemDetail.properties.code");
        assertEquals("string", codeProperty.get("type"));
        assertTrue(((List<String>) codeProperty.get("enum")).contains("ROADMAP_NODE_NOT_FOUND"));
        assertTrue(((List<String>) codeProperty.get("enum"))
                .contains("ROADMAP_NODE_RETRIES_OUT_OF_RANGE"));

        assertTrue(((List<String>) codeProperty.get("enum"))
                .contains("ROADMAP_RULE_MIN_XP_INVALID"));

        // Regeneration must retain the additive chest contract without introducing hour caps.
        Map<String, Map<String, Object>> chestProperties = document.read(
                "$.components.schemas.ChestConfigRequest.properties");
        assertFalse(chestProperties.get("cooldown_hours").containsKey("maximum"));
        assertFalse(chestProperties.get("expiration_hours").containsKey("maximum"));
        assertEquals(59, chestProperties.get("cooldown_minutes").get("maximum"));
        assertEquals(59, chestProperties.get("expiration_minutes").get("maximum"));
        assertTrue(chestProperties.containsKey("show_countdown"));
        Map<String, Object> chestStatusProperties = document.read(
                "$.components.schemas.StudentChestStatus.properties");
        assertTrue(chestStatusProperties.containsKey("show_countdown"));

        List<String> rankingSchemas = List.of("RankingSettings", "StudentRankingView", "StaffRankingView");
        for (String schema : rankingSchemas) {
            Map<String, Object> properties = document.read("$.components.schemas." + schema + ".properties");
            assertTrue(properties.containsKey("rules"), schema);
        }
        Map<String, Object> rankingStats = document.read("$.components.schemas.RankingRowStats.properties");
        assertTrue(rankingStats.containsKey("ranking_state"));

        document.delete("$.servers");
        Path specs = Paths.get("docs/api_doc");
        Files.createDirectories(specs);
        Files.writeString(specs.resolve("swagger.json"), document.jsonString());

        assertSwaggerUiAvailable(client, "/swagger-ui.html");
        assertSwaggerUiAvailable(client, "/swagger-ui/index.html");
    }

    private void assertSwaggerUiAvailable(HttpClient client, String path)
            throws IOException, InterruptedException {
        URI uri = URI.create("http://localhost:" + this.port + path);
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertTrue(response.body().contains("Swagger UI"));
    }
}
