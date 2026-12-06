package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ChallengeProvisioningException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ChallengeProvisioningGuardTest {

    private final ChallengeProvisioningProperties properties = new ChallengeProvisioningProperties();

    private final ChallengeProvisioningGuard guard = new ChallengeProvisioningGuard(properties);

    @Test
    void aReadyChallengePasses() {
        assertThatCode(() -> guard.requireReady(challenge(ProvisioningStatus.READY)))
                .doesNotThrowAnyException();
    }

    @Test
    void aChallengeWithoutAnExplicitStatusCountsAsReady() {
        PracticalChallengeEntity legacy = PracticalChallengeEntity.builder()
                .id("challenge-1")
                .provisioningStatus(null)
                .build();

        assertThatCode(() -> guard.requireReady(legacy)).doesNotThrowAnyException();
    }

    @Test
    void aProvisioningChallengeIsRefusedWithRetryAfter() {
        properties.setRetryAfterSeconds(5);

        assertThatThrownBy(() -> guard.requireReady(challenge(ProvisioningStatus.PROVISIONING)))
                .isInstanceOf(ChallengeProvisioningException.class)
                .satisfies(thrown -> {
                    ChallengeProvisioningException refusal = (ChallengeProvisioningException) thrown;
                    assertThat(refusal.getChallengeId()).isEqualTo("challenge-1");
                    assertThat(refusal.getStatus()).isEqualTo(ProvisioningStatus.PROVISIONING);
                    assertThat(refusal.getRetryAfterSeconds()).isEqualTo(5);
                });
    }

    @Test
    void aFailedChallengeIsRefusedWithoutRetryAfter() {
        assertThatThrownBy(() -> guard.requireReady(challenge(ProvisioningStatus.FAILED)))
                .isInstanceOf(ChallengeProvisioningException.class)
                .satisfies(thrown -> assertThat(((ChallengeProvisioningException) thrown).getRetryAfterSeconds())
                        .isZero());
    }

    @Test
    void theDefaultGuardRefusesWithTheDefaultHint() {
        assertThatThrownBy(() -> ChallengeProvisioningGuard.withDefaultHint()
                .requireReady(challenge(ProvisioningStatus.PROVISIONING)))
                .isInstanceOf(ChallengeProvisioningException.class)
                .satisfies(thrown -> assertThat(((ChallengeProvisioningException) thrown).getRetryAfterSeconds())
                        .isEqualTo(3));
    }

    private static PracticalChallengeEntity challenge(ProvisioningStatus status) {
        return PracticalChallengeEntity.builder()
                .id("challenge-1")
                .provisioningStatus(status)
                .build();
    }
}
