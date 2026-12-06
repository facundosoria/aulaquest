package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.exceptions.AttemptContextChangedException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeTemplateNotReadyException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderUnprocessableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProvisioningFailureTest {

    @Test
    void aRejectedCredentialIsRetryableWithItsOwnCode() {
        ProvisioningFailure failure = ProvisioningFailure.of(new ProviderAuthException("no token"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED);
        assertThat(failure.retryable()).isTrue();
        assertThat(failure.retryAfterSeconds()).isZero();
    }

    @Test
    void aRateLimitIsRetryableAndHonoursItsHint() {
        ProvisioningFailure failure = ProvisioningFailure.of(new ProviderRateLimitException("slow down", 7));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED);
        assertThat(failure.retryable()).isTrue();
        assertThat(failure.retryAfterSeconds()).isEqualTo(7);
    }

    @Test
    void aTransientFailureIsRetryableAsAnOutage() {
        ProvisioningFailure failure = ProvisioningFailure.of(new ProviderTransientException("provider is down"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.SERVICE_UNAVAILABLE);
        assertThat(failure.retryable()).isTrue();
    }

    @Test
    void aMissingRepositoryRightAfterGeneratingItCountsAsAnOutage() {
        ProvisioningFailure failure = ProvisioningFailure.of(new ProviderNotFoundException("not yet"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.SERVICE_UNAVAILABLE);
        assertThat(failure.retryable()).isTrue();
    }

    @Test
    void aReferenceRaceIsRetryable() {
        ProvisioningFailure failure = ProvisioningFailure.of(new RepositoryConflictException("ref moved"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT);
        assertThat(failure.retryable()).isTrue();
    }

    @Test
    void aChallengeThatChangedAfterTheSnapshotIsStoredWithItsOwnCodeAndNeverRetried() {
        ProvisioningFailure failure = ProvisioningFailure.of(new AttemptContextChangedException(
                "The challenge changed during attempt provisioning: statement", List.of("statement")));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_ATTEMPT_CONTEXT_CHANGED);
        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void aPermanentProviderRejectionIsNotRetryable() {
        ProvisioningFailure failure = ProvisioningFailure.of(
                new ProviderUnprocessableException("generate refused"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.BAD_GATEWAY);
        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void aMissingWorkspaceConfigurationIsNotRetryable() {
        ProvisioningFailure failure = ProvisioningFailure.of(new WorkspaceNotConfiguredException("no git config"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_WORKSPACE_NOT_CONFIGURED);
        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void aHiddenTestRelocationConflictHasItsOwnNonRetryableCode() {
        ProvisioningFailure failure = ProvisioningFailure.of(new HiddenTestRelocationConflictException("a/b"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT);
        assertThat(failure.retryable()).isFalse();
        assertThat(ProvisioningFailure.isRetryable("PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT")).isFalse();
    }

    @Test
    void aTemplateThatIsNotReadyIsNotRetryable() {
        ProvisioningFailure failure = ProvisioningFailure.of(new ChallengeTemplateNotReadyException("missing"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.PRACTICAL_TEMPLATE_NOT_READY);
        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void anUnknownFailureIsAnInternalError() {
        ProvisioningFailure failure = ProvisioningFailure.of(new IllegalStateException("unexpected"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.INTERNAL_ERROR);
        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void aGenericClientRejectionIsNotRetryable() {
        ProvisioningFailure failure = ProvisioningFailure.of(new ProviderClientException("refused"));

        assertThat(failure.code()).isEqualTo(PracticalErrorCode.BAD_GATEWAY);
        assertThat(failure.retryable()).isFalse();
    }

    @Test
    void storedRetryableCodesAreRecognizedByTheirWireName() {
        assertThat(ProvisioningFailure.isRetryable(
                PracticalErrorCode.PRACTICAL_GIT_CREDENTIAL_REJECTED.code())).isTrue();
        assertThat(ProvisioningFailure.isRetryable(
                PracticalErrorCode.PRACTICAL_GIT_PROVIDER_RATE_LIMITED.code())).isTrue();
        assertThat(ProvisioningFailure.isRetryable(PracticalErrorCode.SERVICE_UNAVAILABLE.code())).isTrue();
        assertThat(ProvisioningFailure.isRetryable(PracticalErrorCode.PRACTICAL_REPOSITORY_CONFLICT.code())).isTrue();
        assertThat(ProvisioningFailure.isRetryable(PracticalErrorCode.BAD_GATEWAY.code())).isFalse();
        assertThat(ProvisioningFailure.isRetryable(PracticalErrorCode.INTERNAL_ERROR.code())).isFalse();
        assertThat(ProvisioningFailure.isRetryable(null)).isFalse();
    }
}
