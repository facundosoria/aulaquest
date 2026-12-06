package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.web;

import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitAuthorizationNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBaseUrlNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitBootstrapInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitChallengeIdRequiredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitCommandNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitDeviceLabelInvalidException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitExchangeRateLimitedException;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application.TeacherGitProfileValidationException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import static org.assertj.core.api.Assertions.assertThat;

/** Every creation and exchange refusal is a no-store problem, with its status and headers intact. */
class TeacherGitCredentialExceptionHandlerTest {

    private static final String NO_STORE = "no-store";

    private final TeacherGitCredentialExceptionHandler handler = new TeacherGitCredentialExceptionHandler();

    @Test
    void creationAndExchangeRefusalsAreNoStore() {
        assertProblem(handler.bootstrapInvalid(new TeacherGitBootstrapInvalidException()), HttpStatus.UNAUTHORIZED);
        assertProblem(handler.challengeIdRequired(new TeacherGitChallengeIdRequiredException()), HttpStatus.BAD_REQUEST);
        assertProblem(handler.authorizationNotFound(new TeacherGitAuthorizationNotFoundException()),
                HttpStatus.NOT_FOUND);
        assertProblem(handler.creationValidation(new TeacherGitProfileValidationException("group_id", "invalid")),
                HttpStatus.BAD_REQUEST);
        assertProblem(handler.deviceLabelInvalid(new TeacherGitDeviceLabelInvalidException()), HttpStatus.BAD_REQUEST);
        assertProblem(handler.challengeNotFound(new PracticalChallengeNotFoundException("challenge-1")),
                HttpStatus.NOT_FOUND);
        assertProblem(handler.challengeEditForbidden(new PracticalChallengeEditForbiddenException("challenge-1")),
                HttpStatus.FORBIDDEN);
        assertProblem(handler.baseUrlNotConfigured(new TeacherGitBaseUrlNotConfiguredException()),
                HttpStatus.SERVICE_UNAVAILABLE);
        assertProblem(handler.commandNotConfigured(new TeacherGitCommandNotConfiguredException()),
                HttpStatus.SERVICE_UNAVAILABLE);
    }

    @Test
    void rateLimitedKeepsTheRetryAfterHintAndIsNoStore() {
        ResponseEntity<ErrorApi> response = handler.exchangeRateLimited(
                new TeacherGitExchangeRateLimitedException(17));

        assertProblem(response, HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("17");
    }

    @Test
    void provisioningKeepsItsRetryAfterHintAndIsNoStore() {
        ResponseEntity<ErrorApi> response = handler.challengeProvisioning(
                new ChallengeProvisioningException("challenge-1", ProvisioningStatus.PROVISIONING, 42));

        assertProblem(response, HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("42");
    }

    private static void assertProblem(ResponseEntity<ErrorApi> response, HttpStatus status) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo(NO_STORE);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().getStatus()).isEqualTo(status.value());
    }
}
