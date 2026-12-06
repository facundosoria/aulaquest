package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Isolated unit test suite covering temporal boundary conditions and deadline
 * calculations in {@link AttemptExpirationPolicy}.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.ExcessivePublicCount"})
class AttemptExpirationPolicyTemporalEdgeCasesTest {

    private static final LocalDateTime BASE_TIME = LocalDateTime.of(2026, 10, 15, 10, 0, 0);

    @Test
    @DisplayName("effectiveAction returns configured action when present on version")
    void effectiveActionReturnsConfiguredAction() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .onTimeLimit(TimeLimitAction.CLOSE)
                .build();

        TimeLimitAction action = AttemptExpirationPolicy.effectiveAction(
                version, ChallengeType.THEORETICAL);

        assertThat(action).isEqualTo(TimeLimitAction.CLOSE);
    }

    @Test
    @DisplayName("effectiveAction defaults to SUBMIT for theoretical when version has no action")
    void effectiveActionDefaultsToSubmitForTheoretical() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .onTimeLimit(null)
                .build();

        TimeLimitAction action = AttemptExpirationPolicy.effectiveAction(
                version, ChallengeType.THEORETICAL);

        assertThat(action).isEqualTo(TimeLimitAction.SUBMIT);
    }

    @Test
    @DisplayName("effectiveAction defaults to MARK_LATE for practical when version has no action")
    void effectiveActionDefaultsToMarkLateForPractical() {
        ChallengeVersionEntity version = ChallengeVersionEntity.builder()
                .onTimeLimit(null)
                .build();

        TimeLimitAction action = AttemptExpirationPolicy.effectiveAction(
                version, ChallengeType.PRACTICAL);

        assertThat(action).isEqualTo(TimeLimitAction.MARK_LATE);
    }

    @Test
    @DisplayName("effectiveAction defaults to MARK_LATE when version and type are null")
    void effectiveActionDefaultsToMarkLateWhenNull() {
        TimeLimitAction action = AttemptExpirationPolicy.effectiveAction(null, null);

        assertThat(action).isEqualTo(TimeLimitAction.MARK_LATE);
    }

    @Test
    @DisplayName("isActiveExpired verifies candidate state, timer existence, and boundary time")
    void isActiveExpiredEvaluatesBoundaryConditions() {
        AttemptEntity startedActive = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .expiresAt(BASE_TIME)
                .build();

        assertThat(AttemptExpirationPolicy.isActiveExpired(null, BASE_TIME)).isFalse();

        AttemptEntity nonStarted = AttemptEntity.builder()
                .status(AttemptStatus.SUBMITTED)
                .expiresAt(BASE_TIME)
                .build();
        assertThat(AttemptExpirationPolicy.isActiveExpired(nonStarted, BASE_TIME)).isFalse();

        AttemptEntity noTimer = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .expiresAt(null)
                .build();
        assertThat(AttemptExpirationPolicy.isActiveExpired(noTimer, BASE_TIME)).isFalse();

        assertThat(AttemptExpirationPolicy.isActiveExpired(startedActive, BASE_TIME.minusSeconds(1)))
                .isFalse();
        assertThat(AttemptExpirationPolicy.isActiveExpired(startedActive, BASE_TIME))
                .isTrue();
        assertThat(AttemptExpirationPolicy.isActiveExpired(startedActive, BASE_TIME.plusSeconds(1)))
                .isTrue();
    }

    @Test
    @DisplayName("isCorrectionOverdue evaluates candidate status, AI flag, and submission cutoff")
    void isCorrectionOverdueEvaluatesConditions() {
        LocalDateTime cutoff = BASE_TIME;

        assertThat(AttemptExpirationPolicy.isCorrectionOverdue(null, cutoff)).isFalse();

        AttemptEntity notSubmitted = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .submittedAt(cutoff.minusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isCorrectionOverdue(notSubmitted, cutoff)).isFalse();

        AttemptEntity aiPending = AttemptEntity.builder()
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(true)
                .submittedAt(cutoff.minusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isCorrectionOverdue(aiPending, cutoff)).isFalse();

        AttemptEntity noSubmissionTime = AttemptEntity.builder()
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(false)
                .submittedAt(null)
                .build();
        assertThat(AttemptExpirationPolicy.isCorrectionOverdue(noSubmissionTime, cutoff)).isFalse();

        AttemptEntity submittedBeforeCutoff = AttemptEntity.builder()
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(false)
                .submittedAt(cutoff.minusSeconds(1))
                .build();
        assertThat(AttemptExpirationPolicy.isCorrectionOverdue(submittedBeforeCutoff, cutoff)).isTrue();

        AttemptEntity submittedAfterCutoff = AttemptEntity.builder()
                .status(AttemptStatus.SUBMITTED)
                .aiEvaluationPending(false)
                .submittedAt(cutoff.plusSeconds(1))
                .build();
        assertThat(AttemptExpirationPolicy.isCorrectionOverdue(submittedAfterCutoff, cutoff)).isFalse();
    }

    @Test
    @DisplayName("isManualOverdue checks status and prefers updatedAt over submittedAt")
    void isManualOverdueChecksTimestamps() {
        LocalDateTime cutoff = BASE_TIME;

        assertThat(AttemptExpirationPolicy.isManualOverdue(null, cutoff)).isFalse();

        AttemptEntity notManual = AttemptEntity.builder()
                .status(AttemptStatus.EVALUATING)
                .build();
        assertThat(AttemptExpirationPolicy.isManualOverdue(notManual, cutoff)).isFalse();

        AttemptEntity noTimestamps = AttemptEntity.builder()
                .status(AttemptStatus.PENDING_MANUAL)
                .build();
        assertThat(AttemptExpirationPolicy.isManualOverdue(noTimestamps, cutoff)).isTrue();

        AttemptEntity updatedBeforeCutoff = AttemptEntity.builder()
                .status(AttemptStatus.PENDING_MANUAL)
                .updatedAt(cutoff.minusMinutes(5))
                .submittedAt(cutoff.plusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isManualOverdue(updatedBeforeCutoff, cutoff)).isTrue();

        AttemptEntity fallbackSubmittedBeforeCutoff = AttemptEntity.builder()
                .status(AttemptStatus.PENDING_MANUAL)
                .updatedAt(null)
                .submittedAt(cutoff.minusMinutes(5))
                .build();
        assertThat(AttemptExpirationPolicy.isManualOverdue(fallbackSubmittedBeforeCutoff, cutoff)).isTrue();

        AttemptEntity updatedAfterCutoff = AttemptEntity.builder()
                .status(AttemptStatus.PENDING_MANUAL)
                .updatedAt(cutoff.plusMinutes(5))
                .build();
        assertThat(AttemptExpirationPolicy.isManualOverdue(updatedAfterCutoff, cutoff)).isFalse();
    }

    @Test
    @DisplayName("isAbandoned verifies started and late flags, preferring updatedAt over expiresAt")
    void isAbandonedEvaluatesInactivity() {
        LocalDateTime cutoff = BASE_TIME;

        assertThat(AttemptExpirationPolicy.isAbandoned(null, cutoff)).isFalse();
        assertThat(AttemptExpirationPolicy.isAbandoned(AttemptEntity.builder().build(), null)).isFalse();

        AttemptEntity notStarted = AttemptEntity.builder()
                .status(AttemptStatus.FAILED)
                .isLate(true)
                .updatedAt(cutoff.minusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isAbandoned(notStarted, cutoff)).isFalse();

        AttemptEntity notLate = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .isLate(false)
                .updatedAt(cutoff.minusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isAbandoned(notLate, cutoff)).isFalse();

        AttemptEntity abandonedByUpdate = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .isLate(true)
                .updatedAt(cutoff.minusMinutes(5))
                .expiresAt(cutoff.plusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isAbandoned(abandonedByUpdate, cutoff)).isTrue();

        AttemptEntity abandonedByExpiry = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .isLate(true)
                .updatedAt(null)
                .expiresAt(cutoff.minusMinutes(5))
                .build();
        assertThat(AttemptExpirationPolicy.isAbandoned(abandonedByExpiry, cutoff)).isTrue();

        AttemptEntity activeLate = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .isLate(true)
                .updatedAt(cutoff.plusMinutes(5))
                .build();
        assertThat(AttemptExpirationPolicy.isAbandoned(activeLate, cutoff)).isFalse();
    }

    @Test
    @DisplayName("isStaleSyncProvisioning verifies status, budget flag, and creation cutoff")
    void isStaleSyncProvisioningEvaluatesConditions() {
        LocalDateTime cutoff = BASE_TIME;

        assertThat(AttemptExpirationPolicy.isStaleSyncProvisioning(null, cutoff)).isFalse();
        assertThat(AttemptExpirationPolicy.isStaleSyncProvisioning(
                AttemptEntity.builder().build(), null)).isFalse();

        AttemptEntity notProvisioning = AttemptEntity.builder()
                .status(AttemptStatus.STARTED)
                .createdAt(cutoff.minusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isStaleSyncProvisioning(notProvisioning, cutoff)).isFalse();

        AttemptEntity uncountedBudget = AttemptEntity.builder()
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(false)
                .createdAt(cutoff.minusMinutes(10))
                .build();
        assertThat(AttemptExpirationPolicy.isStaleSyncProvisioning(uncountedBudget, cutoff)).isFalse();

        AttemptEntity staleProvisioning = AttemptEntity.builder()
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(true)
                .createdAt(cutoff.minusMinutes(5))
                .build();
        assertThat(AttemptExpirationPolicy.isStaleSyncProvisioning(staleProvisioning, cutoff)).isTrue();

        AttemptEntity recentProvisioning = AttemptEntity.builder()
                .status(AttemptStatus.PROVISIONING)
                .countsTowardBudget(true)
                .createdAt(cutoff.plusMinutes(5))
                .build();
        assertThat(AttemptExpirationPolicy.isStaleSyncProvisioning(recentProvisioning, cutoff)).isFalse();
    }
}
