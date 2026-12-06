package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationProblem;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Locks the published OpenAPI contract of the verification endpoint: the
 * service-only route, the success body and safe problem schema references
 * instead of the shared error enum.
 */
class GitHubInstallationVerificationOpenApiTest {

    private static final String OPERATION = "verifyInstallation";

    private static final String SCOPE = "practical-challenge.github.installation.verify";

    private static Method operation() throws NoSuchMethodException {
        return GitHubInstallationVerificationController.class.getDeclaredMethod(OPERATION, String.class);
    }

    @Test
    void publishesThePrivateRouteAndItsTwoHalfSecurityRule() throws Exception {
        RequestMapping controllerMapping = GitHubInstallationVerificationController.class
                .getAnnotation(RequestMapping.class);
        GetMapping operationMapping = operation().getAnnotation(GetMapping.class);
        PreAuthorize authorization = operation().getAnnotation(PreAuthorize.class);

        assertThat(controllerMapping.value())
                .containsExactly("${app.api.private-path}/internal/github/app-installations");
        assertThat(operationMapping.value()).containsExactly("/{installation_id}");
        assertThat(operation().getParameters()[0].getAnnotation(PathVariable.class).value())
                .isEqualTo("installation_id");
        assertThat(authorization.value()).isEqualTo("hasRole('MS') and hasAuthority('" + SCOPE + "')");
    }

    @Test
    void theGetOperationDeclaresNoRequestBodyOrConsumes() throws Exception {
        GetMapping mapping = operation().getAnnotation(GetMapping.class);

        assertThat(mapping.consumes()).isEmpty();
        assertThat(operation().getParameters()).hasSize(1);
        assertThat(operation().getParameters()[0].isAnnotationPresent(PathVariable.class)).isTrue();
    }

    @Test
    void documentsTheSuccessAndEverySafeProblemResponse() throws Exception {
        Operation operation = operation().getAnnotation(Operation.class);
        ApiResponses responses = operation().getAnnotation(ApiResponses.class);
        Map<String, ApiResponse> byCode = Arrays.stream(responses.value())
                .collect(Collectors.toMap(ApiResponse::responseCode, response -> response));

        assertThat(operation).isNotNull();
        assertThat(operation.summary()).isNotBlank();
        assertThat(byCode).containsKeys("200", "400", "401", "403", "404", "422", "502", "503");
        assertThat(byCode.get("200").content()[0].mediaType()).isEqualTo("application/json");
        assertThat(byCode.get("200").content()[0].schema().implementation())
                .isEqualTo(GitHubInstallationVerificationResponse.class);
        for (String code : new String[] {"400", "404", "422", "502", "503"}) {
            assertThat(byCode.get(code).content()[0].mediaType()).isEqualTo("application/problem+json");
            assertThat(byCode.get(code).content()[0].schema().implementation())
                    .as("problem schema of status " + code)
                    .isEqualTo(GitHubInstallationVerificationProblem.class);
        }
        for (String code : new String[] {"401", "403"}) {
            assertThat(byCode.get(code).content()[0].mediaType()).isEqualTo("application/problem+json");
            assertThat(byCode.get(code).description()).containsIgnoringCase("platform");
            assertThat(byCode.get(code).content()[0].schema().implementation())
                    .as("platform failure must stay outside the installation failure schema")
                    .isNotEqualTo(GitHubInstallationVerificationProblem.class);
        }
    }

    @Test
    void theSuccessBodyUsesOnlyTheThreeSnakeCaseFields() throws Exception {
        GitHubInstallationVerificationResponse response = new GitHubInstallationVerificationResponse(
                123456789L, "canonical-organization", "Organization");

        JsonNode body = JsonMapper.builder().build().readTree(
                JsonMapper.builder().build().writeValueAsString(response));

        assertThat(body.propertyNames())
                .containsExactlyInAnyOrder("installation_id", "organization", "target_type");
        assertThat(body.get("installation_id").asLong()).isEqualTo(123456789L);
        assertThat(body.get("organization").asString()).isEqualTo("canonical-organization");
        assertThat(body.get("target_type").asString()).isEqualTo("Organization");
    }
}
