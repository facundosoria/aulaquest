package ar.edu.utn.frc.tup.p4.config;

import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.lang.reflect.Parameter;
import java.util.Map;


/** Valid wire inputs for the permission-only HTTP matrix; application collaborators are separate test boundaries. */
final class PermissionHttpRequests {
    private static final String FILES = "\"files\":[{\"path\":\"Main.java\",\"content\":\"class Main {}\"}]";
    private static final String DOCUMENT = """
            {"schema_version":1,"language":"JAVA","passing_threshold":60,"instruction_sections":[],
             "items":[{"item_id":"correctness","source":"DETERMINISTIC","ref_type":"DIMENSION",
               "ref_id":"correctness","weight":100,"priority":1,"configuration":{}}]}
            """;
    private PermissionHttpRequests() {
    }

    static MockHttpServletRequestBuilder request(PermissionEndpointHttpMatrixTest.Route route) {
        String path = route.mapping().getPatternValues().iterator().next()
                .replace("{type}", "ALGORITHMS_WITH_AUTOMATIC_TESTS")
                .replaceAll("\\{[^}]+}", PermissionEndpointHttpMatrixTest.ID);
        var builder = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                HttpMethod.valueOf(route.mapping().getMethodsCondition().getMethods().iterator().next().name()), path)
                .header("Idempotency-Key", "matrix-key").contentType(MediaType.APPLICATION_JSON);
        for (Parameter parameter : route.handler().getMethod().getParameters()) {
            RequestParam query = AnnotatedElementUtils.findMergedAnnotation(parameter, RequestParam.class);
            if (query != null && query.required() && !Map.class.isAssignableFrom(parameter.getType())) {
                String name = query.name().isBlank() ? parameter.getName() : query.name();
                builder.param(name, "organization_id".equals(name)
                        ? PermissionEndpointHttpMatrixTest.ORGANIZATION.toString() : value(parameter.getType()));
            }
            if (parameter.isAnnotationPresent(RequestBody.class)) {
                builder.content(route.handler().getBeanType().getSimpleName().equals("AssistantUsageBudgetController")
                        ? "{\"max_turns\":null}" : body(parameter.getType()));
            }
        }
        if (route.handler().getBeanType().getSimpleName().equals("PublicationController")
                && route.handler().getMethod().getName().equals("freeze")) {
            builder.header("X-Delegated-User", PermissionEndpointHttpMatrixTest.ID);
        }
        return builder;
    }

    private static String value(Class<?> type) {
        if (type.isEnum()) {
            return type.getEnumConstants()[0].toString();
        }
        if (type == int.class || type == Integer.class || type == long.class || type == Long.class) {
            return "1";
        }
        return PermissionEndpointHttpMatrixTest.ID;
    }

    private static String body(Class<?> type) {
        return switch (type.getSimpleName()) {
            case "AttemptCreateRequest" -> "{\"attempt_id\":\""
                    + PermissionEndpointHttpMatrixTest.ID + "\",\"practical_challenge_id\":\""
                    + PermissionEndpointHttpMatrixTest.ID + "\",\"student_id\":\""
                    + PermissionEndpointHttpMatrixTest.ID + "\",\"course_cohort_id\":\""
                    + PermissionEndpointHttpMatrixTest.ID + "\"}";
            case "FreezePublicationRequest" -> "{\"challenge_id\":\""
                    + PermissionEndpointHttpMatrixTest.ID + "\",\"operation_id\":\"matrix-operation\","
                    + "\"draft_revision\":\"matrix-revision\",\"requested_by\":\""
                    + PermissionEndpointHttpMatrixTest.ID + "\"}";
            case "AuthoringOperationRequest" -> "{\"instruction\":\"Improve validation\"}";
            case "AuthoringDecisionRequest" -> "{\"decision\":\"REJECT\",\"accepted_paths\":[]}";
            case "BugFixPreviewRequest", "RefactoringPreviewRequest", "WorkspaceSyncRequest" -> "{" + FILES + "}";
            case "EvaluationRequest" -> "{\"submission_id\":\"" + PermissionEndpointHttpMatrixTest.ID
                    + "\",\"challenge_id\":\"" + PermissionEndpointHttpMatrixTest.ID + "\",\"language\":\"JAVA\"}";
            case "LlmGradingPromptApprovalRequest" -> "{\"rubric_version_id\":\"" + PermissionEndpointHttpMatrixTest.ID
                    + "\",\"preview_sha256\":\"" + "a".repeat(64) + "\"}";
            case "WriteRequest" -> type.getEnclosingClass().getSimpleName().equals("GradingPlanTemplateViews")
                    ? "{\"name\":\"Template\",\"document\":" + DOCUMENT + "}"
                    : "{\"document\":" + DOCUMENT + "}";
            case "PromptDraftRequest" -> "{\"document\":" + DOCUMENT + "}";
            case "Request" -> "{\"document\":" + DOCUMENT + ",\"cases\":[{\"case_id\":\"case\",\"items\":[]}]}";
            case "CreateRequest" -> "{\"plan_version_id\":\"" + PermissionEndpointHttpMatrixTest.ID
                    + "\",\"reason\":\"Matrix recalculation\"}";
            case "ResolveRequest" -> "{\"resolution\":\"KEEP_MANUAL\"}";
            case "InlineAnswerRequest" -> "{\"revision\":0}";
            case "LlmGradingRubricRequest" -> """
                    {"criteria":[{"criterion_id":"correctness","label":"Correctness","description":"Works","weight":100}],
                     "instruction_sections":[]}
                    """;
            case "LlmGradingEvaluatorRequest" -> "{\"evaluator\":\"INTERNAL\"}";
            case "PracticalChallengeRequest" -> "{\"challenge_id\":\"" + PermissionEndpointHttpMatrixTest.ID
                    + "\",\"course_id\":\"" + PermissionEndpointHttpMatrixTest.ID + "\"}";
            case "ChallengeCopyRequest" -> "{\"source_challenge_id\":\"" + PermissionEndpointHttpMatrixTest.ID
                    + "\",\"destination_challenge_id\":\"" + PermissionEndpointHttpMatrixTest.ID
                    + "\",\"source_revision\":\"" + "a".repeat(40)
                    + "\",\"target_professor_id\":\"" + PermissionEndpointHttpMatrixTest.ID + "\"}";
            case "PracticalChallengeUpdateRequest" -> "{\"statement\":\"Solve the problem\"}";
            case "CreateReviewMarkRequest" -> "{\"confirm\":false}";
            case "SqlRunScriptRequest" -> "{\"sql\":\"SELECT 1\"}";
            case "TeacherGitBootstrapRequest" -> "{\"device_label\":\"Test device\"}";
            case "TemplateSyncRequest" -> "{" + FILES + ",\"commit_message\":\"Update template\",\"expected_refs\":[]}";
            case "TutorMessageRequest" -> "{\"content\":\"How should I approach this?\"}";
            case "ReviewAnchorPreviewRequest" -> "{\"content\":{},\"anchor\":{\"file_path\":\"src/Main.java\","
                    + "\"side\":\"NEW\",\"start_line\":1,\"end_line\":1}}";
            case "JsonNode" -> "{\"socratic_tutor_max_tokens\":null,\"assisted_max_tokens\":null,"
                    + "\"agent_max_tokens\":null}";
            case "DeadlineRequest" -> "{\"deadline\":\"2026-10-28T12:00:00Z\"}";
            default -> "{}";
        };
    }
}
