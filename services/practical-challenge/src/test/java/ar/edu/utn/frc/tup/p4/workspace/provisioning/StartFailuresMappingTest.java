package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Every wire error code of a failed start maps back to its own exception. */
class StartFailuresMappingTest {

    private static final String MESSAGE = "The student workspace could not be prepared";

    @Test
    void mapsEachKnownErrorCodeToItsOwnException() {
        assertThat(of(PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED)).isExactlyInstanceOf(ProviderAuthException.class);
        assertThat(of(PracticalErrorCode.SERVICE_UNAVAILABLE)).isExactlyInstanceOf(ProviderTransientException.class);
        assertThat(of(PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT))
                .isExactlyInstanceOf(RepositoryConflictException.class);
        assertThat(of(PracticalErrorCode.BAD_GATEWAY)).isExactlyInstanceOf(ProviderClientException.class);
        assertThat(of(PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY))
                .isExactlyInstanceOf(ChallengeTemplateNotReadyException.class);
        assertThat(of(PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED))
                .isExactlyInstanceOf(WorkspaceNotConfiguredException.class);
    }

    @Test
    void keepsTheGenericMessageForEveryMappedException() {
        assertThat(of(PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED).getMessage()).isEqualTo(MESSAGE);
        assertThat(of(PracticalErrorCode.SERVICE_UNAVAILABLE).getMessage()).isEqualTo(MESSAGE);
        assertThat(of(PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT).getMessage()).isEqualTo(MESSAGE);
        assertThat(of(PracticalErrorCode.BAD_GATEWAY).getMessage()).isEqualTo(MESSAGE);
        assertThat(of(PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY).getMessage()).isEqualTo(MESSAGE);
        assertThat(of(PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED).getMessage()).isEqualTo(MESSAGE);
    }

    @Test
    void asksTheCallerToRetryARateLimitAfterFiveSeconds() {
        RuntimeException failure = of(PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED);

        assertThat(failure).isExactlyInstanceOf(ProviderRateLimitException.class);
        assertThat(((ProviderRateLimitException) failure).getRetryAfterSeconds()).isEqualTo(5L);
        assertThat(failure.getMessage()).isEqualTo(MESSAGE);
    }

    @Test
    void listsTheChangedFieldsOfAContextChangeInOrder() {
        RuntimeException failure = StartFailures.of(PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED.code(),
                List.of("language", "version"));

        assertThat(failure).isExactlyInstanceOf(AttemptContextChangedException.class);
        assertThat(failure.getMessage()).isEqualTo("The challenge changed during attempt preparation: language, version");
        assertThat(((AttemptContextChangedException) failure).getFields()).containsExactly("language", "version");
    }

    @Test
    void omitsTheDetailWhenAContextChangeHasNoFields() {
        RuntimeException withoutFields = StartFailures.of(PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED.code());

        assertThat(withoutFields.getMessage()).isEqualTo("The challenge changed during attempt preparation");
        assertThat(((AttemptContextChangedException) withoutFields).getFields()).isEmpty();
    }

    @Test
    void failsWithAnIllegalStateCarryingTheUnknownCode() {
        RuntimeException unknown = StartFailures.of("something-new");

        assertThat(unknown).isExactlyInstanceOf(IllegalStateException.class);
        assertThat(unknown.getMessage()).isEqualTo(MESSAGE + " (something-new)");
        assertThat(StartFailures.of(null)).isExactlyInstanceOf(IllegalStateException.class);
    }

    private static RuntimeException of(PracticalErrorCode code) {
        return StartFailures.of(code.code());
    }
}
