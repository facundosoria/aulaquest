package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.GitHubInstallationVerificationException.Reason;
import ar.edu.utn.frc.tup.p4.workspace.web.dto.GitHubInstallationVerificationProblem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Locks the dedicated lowercase wire contract without touching the global error codes. */
class GitHubInstallationVerificationWireContractTest {

    private static final List<String> FROZEN_CODES = List.of("installation_id_invalid",
            "installation_not_found_for_app", "installation_target_not_organization",
            "github_installation_response_invalid", "github_app_authentication_failed",
            "github_rate_limited", "github_unavailable");

    private static final String DETAIL = "safe detail";

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void serializesOnlyTheDedicatedSnakeCaseMembers() throws Exception {
        GitHubInstallationVerificationProblem problem = new GitHubInstallationVerificationProblem(
                "https://tpi.utn.frc/errors/installation_not_found_for_app", "Not Found", 404, DETAIL,
                "/api/practical-challenge/internal/github/app-installations/1", "installation_not_found_for_app",
                null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(problem));

        List<String> names = new ArrayList<>();
        json.fieldNames().forEachRemaining(names::add);
        assertThat(names).containsExactlyInAnyOrder("type", "title", "status", "detail", "instance", "code");
        assertThat(json.has("retry_after_seconds")).isFalse();
        assertThat(json.path("code").asText()).isEqualTo("installation_not_found_for_app");
        assertThat(json.path("status").asInt()).isEqualTo(404);
    }

    @Test
    void documentsEveryFrozenLowercaseCodeOnTheDedicatedSchema() throws Exception {
        Field code = GitHubInstallationVerificationProblem.class.getDeclaredField("code");
        Schema schema = code.getAnnotation(Schema.class);

        assertThat(schema).isNotNull();
        assertThat(schema.allowableValues()).containsExactlyElementsOf(FROZEN_CODES);
        assertThat(Arrays.stream(Reason.values()).map(Reason::code).toList())
                .containsExactlyElementsOf(FROZEN_CODES);
    }

    @Test
    void leavesTheGlobalErrorCodesUppercaseAndUnchanged() {
        assertThat(PracticalErrorCode.BAD_REQUEST.code()).isEqualTo("BAD_REQUEST");
        assertThat(Arrays.stream(PracticalErrorCode.values()).map(PracticalErrorCode::code))
                .noneMatch(FROZEN_CODES::contains);
    }
}
