package ar.edu.utn.frc.tup.p4.attempts.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** Verifies default fallback and delegation behavior on {@link AttemptOpeningOperations}. */
class AttemptOpeningOperationsDefaultsTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final ReservationOutcome EXPECTED_OUTCOME = new ReservationOutcome(null, List.of());

    private final AttemptOpeningOperations ops = new MinimalAttemptOpeningOperations();
    private final AttemptProvisioningContext context = new AttemptProvisioningContext(
            ID, ID, ID, ID, ID, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL, false, null,
            ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);

    @Test
    void requireStudentGitEligibilityThrowsServiceUnavailable() {
        assertThatThrownBy(() -> ops.requireStudentGitEligibility(ID, ID, ID, ID))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("PRACTICAL_STUDENT_GIT_ELIGIBILITY_UNAVAILABLE");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void reserveOverloadsDelegateToSingleArgReserve() {
        assertThat(ops.reserve(context, List.of(ID))).isSameAs(EXPECTED_OUTCOME);
        assertThat(ops.reserve(context, List.of(ID), 2)).isSameAs(EXPECTED_OUTCOME);
    }

    @Test
    void releasePracticalThrowsUnsupportedException() {
        assertThatThrownBy(() -> ops.releasePractical(context, 1, ID))
                .isInstanceOfSatisfying(AccountingReservationException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("ACCOUNTING_RELEASE_UNSUPPORTED");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void activatePracticalThrowsUnsupportedException() {
        assertThatThrownBy(() -> ops.activatePractical(context, ID, Instant.now(), null, "session-1"))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("PRACTICAL_ACTIVATION_UNSUPPORTED");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    @Test
    void abortPracticalThrowsUnsupportedException() {
        assertThatThrownBy(() -> ops.abortPractical(context, ID, "CANCELLED", "detail"))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, ex -> {
                    assertThat(ex.getCode()).isEqualTo("PRACTICAL_ABORT_UNSUPPORTED");
                    assertThat(ex.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                });
    }

    private static final class MinimalAttemptOpeningOperations implements AttemptOpeningOperations {
        @Override
        public AttemptEligibility checkEligibility(UUID studentId, UUID courseId, UUID nodeId) {
            return null;
        }

        @Override
        public AttemptEligibility previewEligibility(UUID studentId, UUID courseId, UUID nodeId) {
            return null;
        }

        @Override
        public AttemptAvailabilityWindow availabilityWindow(UUID courseId, UUID challengeId, UUID nodeId) {
            return null;
        }

        @Override
        public boolean theoreticalContentExists(UUID challengeId, UUID organizationId) {
            return false;
        }

        @Override
        public ReservationOutcome reserve(AttemptProvisioningContext ctx) {
            return EXPECTED_OUTCOME;
        }

        @Override
        public void provision(AttemptProvisioningContext ctx) {
        }

        @Override
        public PracticalWorkspaceStatus provisionPracticalAsync(AttemptProvisioningContext ctx) {
            return null;
        }

        @Override
        public PracticalWorkspaceStatus practicalProvisioningStatus(AttemptProvisioningContext ctx) {
            return null;
        }
    }
}
