package ar.edu.utn.frc.tup.p4.configs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class SpringDocConfigTest {

    @LocalServerPort
    private int port;

    @Test
    void getDocumentation() throws IOException, InterruptedException {
        HttpClient client = HttpClient.newHttpClient();
        URI uri = URI.create("http://localhost:" + this.port + "/api/practical-challenge/public/v3/api-docs");
        HttpRequest request = HttpRequest.newBuilder(uri).GET().build();
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertTrue(response.statusCode() >= 200 && response.statusCode() < 300);
        assertNotNull(response.body());
        assertTrue(response.body().contains("/api/practical-challenge/public/assessment/sessions"));
        assertTrue(response.body().contains("/api/practical-challenge/assessment/attempts/{attemptId}/evidence/timeline"));
        assertTrue(response.body().contains("/api/practical-challenge/attempts/{attemptId}/tutor/session"));
        assertTrue(response.body().contains("/api/practical-challenge/assessment/sessions/{sessionId}/git/challenge"));

        JsonNode paths = new ObjectMapper().readTree(response.body()).path("paths");
        paths.fieldNames().forEachRemaining(route ->
                assertTrue(!route.startsWith("/actuator"), "the spec must not document the actuator: " + route));
        for (String endpoint : List.of("criteria-presets", "criteria-catalog")) {
            JsonNode parameters = paths.path("/api/practical-challenge/" + endpoint).path("get").path("parameters");
            assertTrue(parameters.toString().contains("\"CSHARP\""), endpoint + " documents CSHARP");
        }
        assertTrue(paths.path("/api/practical-challenge/technology-catalog").has("get"));
        assertTrue(paths.path("/api/practical-challenge/languages").isMissingNode(), "retired languages endpoint");
        JsonNode templateSnapshot = paths.path("/api/practical-challenge/challenge-types/{type}/template-snapshot")
                .path("get");
        assertTrue(templateSnapshot.path("parameters").toString().contains("frontend_kind"),
                "template snapshot frontend selector");
        assertTrue(templateSnapshot.path("responses").has("200"), "template snapshot success response");
        assertTrue(templateSnapshot.path("responses").path("400").path("content")
                .path("application/problem+json").path("schema").path("$ref").asText()
                .endsWith("/ErrorApi"), "template snapshot frontend error schema");
        String prefix = "/api/practical-challenge/attempts/{attemptId}";
        for (String suffix : List.of("/correction/summary", "/corrections/{correctionId}",
                "/submission", "/submission/files", "/submission/diff")) {
            JsonNode operation = paths.path(prefix + suffix).path("get");
            assertTrue(operation.hasNonNull("summary"), suffix);
            for (String status : List.of("200", "403", "404", "503")) {
                assertTrue(operation.path("responses").has(status), suffix + " response " + status);
            }
            for (JsonNode parameter : operation.path("parameters")) {
                assertTrue(!"parameters".equals(parameter.path("name").asText()), suffix);
                if (suffix.startsWith("/submission")) {
                    assertTrue(!"query".equals(parameter.path("in").asText()), suffix);
                }
            }
        }
        for (String status : List.of("400", "409", "413", "502")) {
            assertTrue(paths.path(prefix + "/submission/files").path("get").path("responses").has(status), status);
        }

        JsonNode schemas = new ObjectMapper().readTree(response.body()).path("components").path("schemas");
        for (String name : List.of("GradingPlanDocument", "GradingPlanTemplate", "EvaluationRubricResponse",
                "EvaluationRequest", "PracticalChallengeRequest", "PracticalChallengeResponse")) {
            assertTrue(schemas.path(name).path("properties").path("language").path("enum")
                    .toString().contains("\"CSHARP\""), name + " documents CSHARP");
        }
        assertTrue(schemas.path("CorrectionResponse").path("properties").has("grading_plan"), "original global result");
        assertFields(schemas, "ChallengeComponentsResponse", List.of("challenge_id", "components"));
        assertFields(schemas, "RubricComponent", List.of("id", "technology_id", "function", "root", "language",
                "criteria"));
        assertFields(schemas, "RubricComponentCriterion", List.of("id", "name", "applicability", "reason"));
        assertTrue(schemas.path("ChallengeComponentsResponse").path("properties").path("components").path("items")
                .path("$ref").asText().endsWith("/RubricComponent"), "the components keep their own schema");
        assertFields(schemas, "GradingPlanResult", List.of("plan_version_id", "automatic_grade", "suggested_pass",
                "failed_minimum_item_ids", "items", "type_gate_met", "provisional"));
        assertTrue(schemas.path("GradingPlanSimulationResponse").path("properties").has("mandatory_condition"),
                "a weights-only simulation states its mandatory condition as unverified");
        assertTrue(schemas.path("AttemptDetailResponse").path("properties").has("mandatory_condition"),
                "the attempt carries the condition it is pinned to");
        assertFields(schemas, "MandatoryCondition", List.of("kind", "rule_version"));
        assertFields(schemas, "GradingPlanItemResult", List.of("item_id", "ref_id", "source", "weight",
                "effective_weight", "not_applicable", "priority", "minimum", "score", "exact_contribution",
                "contribution", "label", "description", "feedback", "scoring_guidance", "feedback_language", "ai_pending",
                "next_attempt_at"));
        assertFields(schemas, "GradingPlanAuthoring", List.of("candidate", "active", "pending_prompt_item_ids"));
        String teacherAuthorizations = "/api/practical-challenge/challenges/{challengeId}/git-local/authorizations";
        assertTrue(paths.path(teacherAuthorizations).has("post"), "teacher bootstrap creation");
        assertTrue(paths.path(teacherAuthorizations).has("get"), "teacher authorization metadata");
        assertTrue(paths.path(teacherAuthorizations + "/{authorizationId}").has("delete"), "teacher revocation");
        assertTrue(paths.path("/api/practical-challenge/git-local/bootstrap/exchange").has("post"),
                "desktop bootstrap exchange");
        String teacherLaunchPrefix = "/api/practical-challenge/public/teacher-git";
        for (String script : List.of("/clone.ps1", "/clone.sh")) {
            JsonNode operation = paths.path(teacherLaunchPrefix + script).path("get");
            assertTrue(operation.hasNonNull("summary"), script + " launch script summary");
            assertTrue("string".equals(operation.path("responses").path("200").path("content")
                    .path("text/plain").path("schema").path("type").asText()), script + " plain text body");
        }
        assertFields(schemas, "TeacherGitBootstrapRequest",
                List.of("device_label", "group_id", "access_mode", "expiration"));
        assertFields(schemas, "TeacherGitBootstrapResponse",
                List.of("bootstrap_code", "clone_url", "exchange_url", "expires_at", "command", "bash_command",
                        "short_command", "short_bash_command"));
        assertFields(schemas, "TeacherGitBootstrapExchangeRequest", List.of("bootstrap_code", "challenge_id"));
        JsonNode exchangeContent = paths.path("/api/practical-challenge/git-local/bootstrap/exchange")
                .path("post").path("responses").path("200").path("content");
        assertTrue(exchangeContent.path("application/json").path("schema").path("$ref").asText()
                .endsWith("/TeacherGitBootstrapExchangeResponse"), "JSON exchange schema");
        assertTrue("string".equals(exchangeContent.path("text/plain").path("schema").path("type").asText()),
                "plain exchange token schema");
        assertFields(schemas, "TeacherGitBootstrapExchangeResponse",
                List.of("authorization_id", "challenge_id", "bearer_token", "expires_at"));
        assertFields(schemas, "TeacherGitAuthorizationResponse",
                List.of("authorization_id", "device_label", "created_at", "last_used_at", "expires_at", "revoked_at"));
        assertFields(schemas, "TemplateSyncRequest", List.of("files", "deleted_paths", "expected_refs", "operation_id", "commit_message"));
        assertFields(schemas, "TemplateRefExpectation", List.of("ref", "sha"));
        assertFields(schemas, "TemplateSavePendingResponse", List.of("operation_id", "validation_id"));
        String templateSync = "/api/practical-challenge/challenges/{id}/template/sync";
        String generatedPendingRef = savePendingSchemaRef(paths, templateSync);
        assertTrue(generatedPendingRef.endsWith("/TemplateSavePendingResponse"), "generated 202 save-pending schema");
        Path committed = Paths.get("docs/api_doc/swagger.json");
        if (Files.exists(committed)) {
            JsonNode committedDocument = new ObjectMapper().readTree(committed.toFile());
            assertTrue(generatedPendingRef.equals(savePendingSchemaRef(committedDocument.path("paths"), templateSync)),
                    "committed swagger.json 202 save-pending schema is stale; regenerate it");
            assertTrue(committedDocument.path("components").path("schemas").has("TemplateSavePendingResponse"),
                    "committed swagger.json declares TemplateSavePendingResponse");
        }
        assertFields(schemas, "PracticalChallengeUpdateRequest", List.of("statement", "expected_main_sha"));
        String verificationRoute = "/api/practical-challenge/internal/github/app-installations/{installation_id}";
        JsonNode verification = paths.path(verificationRoute).path("get");
        assertTrue(verification.hasNonNull("summary"), "verification summary");
        assertTrue(!verification.has("requestBody"), "verification has no request body");
        for (String status : List.of("200", "400", "401", "403", "404", "422", "502", "503")) {
            assertTrue(verification.path("responses").has(status), "verification response " + status);
        }
        assertTrue(verification.path("responses").path("200").path("content").path("application/json")
                .path("schema").path("$ref").asText()
                .endsWith("/GitHubInstallationVerificationResponse"), "verification success schema");
        for (String status : List.of("400", "404", "422", "502", "503")) {
            assertTrue(verification.path("responses").path(status).path("content")
                    .path("application/problem+json").path("schema").path("$ref").asText()
                    .endsWith("/GitHubInstallationVerificationProblem"), "verification problem schema " + status);
        }
        List<String> successFields = new java.util.ArrayList<>();
        schemas.path("GitHubInstallationVerificationResponse").path("properties").fieldNames()
                .forEachRemaining(successFields::add);
        assertTrue(successFields.size() == 3
                && successFields.containsAll(List.of("installation_id", "organization", "target_type")),
                "verification success fields");
        List<String> verificationCodes = new java.util.ArrayList<>();
        schemas.path("GitHubInstallationVerificationProblem").path("properties").path("code").path("enum")
                .forEach(code -> verificationCodes.add(code.asText()));
        assertTrue(verificationCodes.equals(List.of("installation_id_invalid", "installation_not_found_for_app",
                "installation_target_not_organization", "github_installation_response_invalid",
                "github_app_authentication_failed", "github_rate_limited", "github_unavailable")),
                "verification problem codes");
        List<String> globalCodes = new java.util.ArrayList<>();
        schemas.path("ErrorApi").path("properties").path("code").path("enum")
                .forEach(code -> globalCodes.add(code.asText()));
        assertTrue(globalCodes.contains("BAD_REQUEST"), "global code remains uppercase");
        assertTrue(globalCodes.stream().noneMatch(verificationCodes::contains),
                "global enum has no lowercase verification codes");
        for (String schema : List.of("EvaluationRubricResponse", "PracticalTechnologyEvaluationResponse")) {
            JsonNode properties = schemas.path(schema).path("properties");
            assertTrue(properties.has("applicable_dimensions"), schema);
            assertTrue(properties.has("available_style_checks"), schema);
        }
        List<String> total = new java.util.ArrayList<>();
        for (String schema : List.of("ErrorApi", "ErrorFieldApi", "FeedbackItem")) {
            List<String> documented = new java.util.ArrayList<>();
            schemas.path(schema).path("properties").path("code").path("enum")
                    .forEach(code -> documented.add(code.asText()));
            assertTrue(!documented.isEmpty(), schema + " documents the codes it can carry as enum");
            total.addAll(documented);
        }
        assertTrue(total.size() == ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.values().length
                && total.stream().distinct().count() == total.size(), "each code is documented on exactly one schema");

        // Contract checks always run; exporting the artifact is an explicit maintenance action.
        if (Boolean.getBoolean("app.docs.export")) {
            Path specs = Paths.get("docs/api_doc");
            Files.createDirectories(specs);
            Files.writeString(specs.resolve("swagger.json"), response.body());
        }
    }

    private static String savePendingSchemaRef(JsonNode paths, String route) {
        return paths.path(route).path("post").path("responses").path("202").path("content")
                .path("*/*").path("schema").path("$ref").asText();
    }

    private static void assertFields(JsonNode schemas, String name, List<String> expected) {
        List<String> actual = new java.util.ArrayList<>();
        schemas.path(name).path("properties").fieldNames().forEachRemaining(actual::add);
        assertTrue(actual.size() == expected.size() && actual.containsAll(expected), name + " fields: " + actual);
    }
}
