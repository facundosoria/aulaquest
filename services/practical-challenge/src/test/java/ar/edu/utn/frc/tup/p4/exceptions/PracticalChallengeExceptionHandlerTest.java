package ar.edu.utn.frc.tup.p4.exceptions;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.sandbox.SandboxUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class PracticalChallengeExceptionHandlerTest {

    private final PracticalChallengeExceptionHandler handler = new PracticalChallengeExceptionHandler();

    @Test
    void pendingSaveReturnsAcceptedWithItsOwnValidationIdentifier() {
        var response = handler.saveValidationPending(
                new ar.edu.utn.frc.tup.p4.bugfix.application.BugFixSavePendingException("save-1", "execution-1"));
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
        assertThat(response.getBody()).isEqualTo(
                new ar.edu.utn.frc.tup.p4.workspace.web.dto.TemplateSavePendingResponse("save-1", "execution-1"));
    }

    @Test
    void mapsAMissingWorkspaceConfigurationToServiceUnavailable() {
        ResponseEntity<ErrorApi> response =
                handler.notConfigured(new WorkspaceNotConfiguredException("No base template is configured"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/workspace-not-configured");
        assertThat(response.getBody().getMessage()).isEqualTo("No base template is configured");
        assertThat(response.getBody().getDetail()).isEqualTo("No base template is configured");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_WORKSPACE_NOT_CONFIGURED");
        assertThat(response.getBody().getParams()).isEmpty();
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsAGradingSuiteRefusalToUnprocessableWithItsCode() {
        ResponseEntity<ErrorApi> response = handler.gradingSuiteMapping(
                new ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException(
                        PracticalErrorCode.PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS, "Suite 'x' spans two folders"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS");
        assertThat(response.getBody().getDetail()).isEqualTo("Suite 'x' spans two folders");
    }

    @Test
    void mapsAGradingPlanModeRefusalToItsOwnTypeInsteadOfDuplicateResource() {
        ResponseEntity<ErrorApi> response = handler.gradingPlanModeUnsupported(new GradingPlanModeUnsupportedException());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/grading-plan-mode-unsupported");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED");
        assertThat(response.getBody().getDetail()).contains("automatic Motor grading mode");
    }

    @Test
    void mapsADuplicateResourceToConflict() {
        ResponseEntity<ErrorApi> response = handler.conflict(new DataIntegrityViolationException("duplicate key"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/duplicate-resource");
        assertThat(response.getBody().getDetail()).isEqualTo("The challenge or attempt already exists");
        assertThat(response.getBody().getCode()).isEqualTo("CONFLICT");
    }

    @Test
    void mapsAMissingProfessorGitIdentityToUnprocessableEntity() {
        ResponseEntity<ErrorApi> response = handler.professorGitNotConfigured();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/professor-git-not-configured");
        assertThat(response.getBody().getDetail())
                .isEqualTo("The professor has no Git account configured for authoring");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_PROFESSOR_GIT_NOT_CONFIGURED");
        assertThat(response.getBody().getParams()).isEmpty();
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsAnUnavailableProfessorIdentityToServiceUnavailable() {
        ResponseEntity<ErrorApi> response = handler.professorIdentityUnavailable();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/identity-unavailable");
        assertThat(response.getBody().getDetail()).isEqualTo("The professor identity could not be resolved");
        assertThat(response.getBody().getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "identity");
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsAnUnderivableRepositoryNameToUnprocessableEntity() {
        ResponseEntity<ErrorApi> response = handler.invalidRepositoryName();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/repository-name-invalid");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_REPOSITORY_NAME_INVALID");
        assertThat(response.getBody().getDetail())
                .isEqualTo("The repository name cannot be derived from the challenge data");
    }

    @Test
    void mapsAMissingCommitMessageToTheValidationProblem() {
        ResponseEntity<ErrorApi> response = handler.invalidCommitMessage();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(response.getBody().getErrors()).hasSize(1);
        assertThat(response.getBody().getErrors().get(0).getField()).isEqualTo("commit_message");
        assertThat(response.getBody().getErrors().get(0).getCode()).isEqualTo("VALIDATION_REQUIRED");
    }

    @Test
    void mapsASandboxFailureToServiceUnavailable() {
        ResponseEntity<ErrorApi> response =
                handler.serviceUnavailable(new SandboxUnavailableException("sandbox down"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/sandbox-unavailable");
        assertThat(response.getBody().getDetail()).isEqualTo("sandbox down");
        assertThat(response.getBody().getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "sandbox");
    }

    @Test
    void mapsAnUnexpectedInternalStateToInternalServerError() {
        ResponseEntity<ErrorApi> response =
                handler.internalError(new IllegalStateException("inconsistent attempt state"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/unexpected-error");
        assertThat(response.getBody().getDetail()).isEqualTo("An unexpected error occurred")
                .doesNotContain("inconsistent");
        assertThat(response.getBody().getCode()).isEqualTo("INTERNAL_ERROR");
    }

    @Test
    void mapsAnUnreadableBodyToBadRequest() {
        ResponseEntity<ErrorApi> response = handler.unreadableRequest();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/malformed-request-body");
        assertThat(response.getBody().getCode()).isEqualTo("BAD_REQUEST");
    }

    @Test
    void carriesTheComponentOfAnUnselectedComponentRefusalAtTopLevelAndInParams() {
        ResponseEntity<ErrorApi> response = handler.bugFixBaseline(new ar.edu.utn.frc.tup.p4.bugfix.application
                .BugFixBaselineException(HttpStatus.BAD_REQUEST,
                PracticalErrorCode.PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT,
                "Private tests of component 'api' are present", java.util.Map.of("component", "api")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_HIDDEN_TESTS_OF_UNSELECTED_COMPONENT");
        assertThat(response.getBody().getType()).endsWith("/hidden-tests-of-unselected-component");
        assertThat(response.getBody().getComponent()).isEqualTo("api");
        assertThat(response.getBody().getParams()).containsEntry("component", "api");
    }
}
