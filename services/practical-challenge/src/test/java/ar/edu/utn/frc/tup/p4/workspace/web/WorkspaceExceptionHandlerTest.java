package ar.edu.utn.frc.tup.p4.workspace.web;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorFieldApi;
import ar.edu.utn.frc.tup.p4.exceptions.ValidationFixtures;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.StudentGitNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.UnsupportedProviderException;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

class WorkspaceExceptionHandlerTest {

    private final WorkspaceExceptionHandler handler = new WorkspaceExceptionHandler();

    @Test
    void mapsAnInvalidPathToProblemJsonBadRequest() {
        ResponseEntity<ErrorApi> response = handler.badRequest(new InvalidWorkspacePathException("bad path"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/invalid-workspace-path");
        assertThat(response.getBody().getMessage()).isEqualTo("bad path");
        assertThat(response.getBody().getDetail()).isEqualTo("bad path");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_WORKSPACE_PATH_INVALID");
        assertThat(response.getBody().getTitle()).isEqualTo("Bad Request");
        assertThat(response.getBody().getParams()).isEmpty();
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsAnUnsupportedProviderToBadRequest() {
        ResponseEntity<ErrorApi> response = handler.badRequest(new UnsupportedProviderException("unsupported"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/unsupported-provider");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_PROVIDER_UNSUPPORTED");
    }

    @Test
    void mapsARejectedProviderCredentialToServiceUnavailableWithItsOwnTitle() {
        ResponseEntity<ErrorApi> response =
                handler.providerCredentialRejected(new ProviderAuthException("rejected"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/provider-credential-rejected");
        assertThat(response.getBody().getError()).isEqualTo("Git provider credential rejected");
        assertThat(response.getBody().getMessage()).isEqualTo("rejected");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_GIT_CREDENTIAL_REJECTED");
        assertThat(response.getBody().getTitle()).isEqualTo("Git provider credential rejected");
        assertThat(response.getBody().getDetail()).isEqualTo("rejected");
    }

    @Test
    void mapsAnOwnerMismatchToForbidden() {
        ResponseEntity<ErrorApi> response = handler.forbidden(new AttemptOwnerMismatchException("foreign"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/attempt-owner-mismatch");
    }

    @Test
    void mapsAConflictToConflict() {
        ResponseEntity<ErrorApi> response = handler.conflict(new RepositoryConflictException("conflict"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/repository-conflict");
    }

    @Test
    void mapsAChallengeTemplateNotReadyToUnprocessableEntityWithItsMessage() {
        ResponseEntity<ErrorApi> response = handler.challengeTemplateNotReady(
                new ChallengeTemplateNotReadyException("the template is not private"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/challenge-template-not-ready");
        assertThat(response.getBody().getMessage()).isEqualTo("the template is not private");
    }

    @Test
    void mapsAHiddenTestRelocationConflictToItsOwnUnprocessableEntityCode() {
        ResponseEntity<ErrorApi> response = handler.hiddenTestRelocationConflict(
                new ar.edu.utn.frc.tup.p4.workspace.provisioning.HiddenTestRelocationConflictException("a/b"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT");
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/hidden-test-relocation-conflict");
    }

    @Test
    void mapsAMissingConfigurationToServiceUnavailable() {
        ResponseEntity<ErrorApi> response =
                handler.notConfigured(new WorkspaceNotConfiguredException("not configured"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/workspace-not-configured");
    }

    @Test
    void mapsAStudentWithoutTheCourseProviderAccountToUnprocessableEntity() {
        ResponseEntity<ErrorApi> response =
                handler.studentGitNotConfigured(new StudentGitNotConfiguredException(GitProviderType.GITHUB));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/student-git-not-configured");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        assertThat(response.getBody().getTitle()).isEqualTo("Unprocessable Entity");
        assertThat(response.getBody().getDetail())
                .isEqualTo("The student has no Git account configured for the course provider");
        assertThat(response.getBody().getParams()).containsExactly(java.util.Map.entry("provider", "github"));
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsAnUnavailableUsersIdentityToServiceUnavailableWithoutTheCause() {
        ResponseEntity<ErrorApi> response = handler.studentIdentityUnavailable();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/identity-unavailable");
        assertThat(response.getBody().getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().getDetail()).isEqualTo("The student identity could not be resolved")
                .doesNotContain("Users");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "identity");
        assertThat(response.getBody().getErrors()).isEmpty();
    }

    @Test
    void mapsATransientProviderFailureToServiceUnavailable() {
        ResponseEntity<ErrorApi> response =
                handler.transientProvider(new ProviderTransientException("transient"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/provider-unavailable");
        assertThat(response.getBody().getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "git-provider");
    }

    @Test
    void mapsAnUnavailableCourseSourceToServiceUnavailable() {
        ResponseEntity<ErrorApi> response = handler.teachingMembershipUnavailable(
                new TeachingMembershipUnavailableException(new RuntimeException("source down")));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/teaching-membership-unavailable");
        assertThat(response.getBody().getDetail()).isEqualTo("The course teaching membership could not be confirmed");
    }

    @Test
    void mapsARateLimitToTooManyRequestsWithRetryAfter() {
        ResponseEntity<ErrorApi> response = handler.rateLimited(new ProviderRateLimitException("slow down", 42L));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("42");
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/provider-rate-limited");
        assertThat(response.getBody().getDetail()).isEqualTo("slow down");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_GIT_PROVIDER_RATE_LIMITED");
        assertThat(response.getBody().getRetryAfterSeconds()).isEqualTo(42L);
        assertThat(response.getBody().getParams()).containsEntry("retryAfterSeconds", 42L);
    }

    @Test
    void mapsAValidationFailureWithFieldErrors() throws Exception {
        ResponseEntity<ErrorApi> response = handler.validationError(ValidationFixtures.invalidBody());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(response.getBody().getErrors()).extracting(ErrorFieldApi::getField)
                .containsExactlyInAnyOrder("name", "code", "quantity", "email");
    }

    @Test
    void mapsAProviderRejectionToBadGatewayWithoutTheProviderDetail() {
        ResponseEntity<ErrorApi> response = handler.providerRejected(new ProviderUnprocessableException(
                "The Git provider rejected the request to /repos/{owner}/{repo}/git/refs with status 422"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/provider-rejected");
        assertThat(response.getBody().getCode()).isEqualTo("BAD_GATEWAY");
        assertThat(response.getBody().getMessage()).isEqualTo("The Git provider rejected the request")
                .doesNotContain("422").doesNotContain("/repos");
        assertThat(response.getBody().getParams()).containsEntry("dependency", "git-provider");
    }

    @Test
    void mapsAMissingProviderResourceToTheSameBadGateway() {
        ResponseEntity<ErrorApi> response = handler.providerRejected(new ProviderNotFoundException("gone"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_GATEWAY);
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/provider-rejected");
    }

    @Test
    void everyAdviceThatInheritsTheMappingsResolvesEachExceptionToASingleHandler() {
        for (Class<?> advice : java.util.List.of(WorkspaceExceptionHandler.class,
                AttemptSubmissionExceptionHandler.class,
                ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeExceptionHandler.class,
                ar.edu.utn.frc.tup.p4.assessment.session.web.SessionExceptionHandler.class,
                ar.edu.utn.frc.tup.p4.tutor.web.TutorExceptionHandler.class)) {
            org.springframework.web.method.annotation.ExceptionHandlerMethodResolver resolver =
                    new org.springframework.web.method.annotation.ExceptionHandlerMethodResolver(advice);

            assertThat(resolver.resolveMethodByThrowable(new ProviderClientException("rejected")))
                    .as(advice.getSimpleName()).isNotNull();
        }
    }

    @Test
    void aRepeatedOperationStillRunningIsARetryableConflictWithItsOwnType() {
        ResponseEntity<ErrorApi> response = handler.templateOperationInFlight(
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationInFlightException(
                        "still running"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("3");
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getType()).isEqualTo("https://tpi.utn.frc/errors/template-operation-in-flight");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT");
    }

    @Test
    void aFinishedOperationRepeatedWithAnotherPayloadIsANonRetryableConflict() {
        ResponseEntity<ErrorApi> response = handler.templateOperationPayloadMismatch(
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning
                        .TemplateOperationPayloadMismatchException("another request"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getFirst("Retry-After")).isNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/template-operation-payload-mismatch");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH");
    }

    @Test
    void aRepeatedOperationWhoseFirstAttemptWroteOnlyPartOfTheSaveIsANonRetryableConflictOfItsOwn() {
        ResponseEntity<ErrorApi> response = handler.templateOperationNotCompleted(
                new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationNotCompletedException(
                        "did not complete"));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getFirst("Retry-After")).isNull();
        assertThat(response.getBody().getType())
                .isEqualTo("https://tpi.utn.frc/errors/template-operation-not-completed");
        assertThat(response.getBody().getCode()).isEqualTo("PRACTICAL_TEMPLATE_OPERATION_NOT_COMPLETED");
    }
}
