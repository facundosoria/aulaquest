package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptResponse;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

class AttemptProvisioningPhaseTest {
    @Test
    void startedPhaseIsOnlyForAsyncAttemptsAndUsesSnakeCase() {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode async = mapper.valueToTree(response(AttemptProvisioningPhase.pendingOrActive(
                AttemptStatus.STARTED, true, null, null)));
        JsonNode sync = mapper.valueToTree(response(AttemptProvisioningPhase.pendingOrActive(
                AttemptStatus.STARTED, null, null, null)));

        assertThat(async.get("provisioning_phase").asText()).isEqualTo("ACTIVE");
        assertThat(async.has("provisioningPhase")).isFalse();
        assertThat(sync.hasNonNull("provisioning_phase")).isFalse();
    }

    @Test
    void cancelledRecoveryNeverNeedsAccountingCompensation() {
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.RECOVERY, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, false))))
                .isEqualTo(AttemptProvisioningPhase.COMPENSATION_NOT_REQUIRED);
    }

    @Test
    void staffAnnulledAttemptIsNotATechnicalCompensation() {
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(true, true, false, true))))
                .isNull();
    }

    @Test
    void pendingPhasesDistinguishPreparationDesktopAndActivation() {
        LocalDateTime now = LocalDateTime.of(2026, 11, 13, 10, 0);

        assertThat(AttemptProvisioningPhase.pendingOrActive(AttemptStatus.PROVISIONING, false, null, null))
                .isEqualTo(AttemptProvisioningPhase.PREPARING_WORKSPACE);
        assertThat(AttemptProvisioningPhase.pendingOrActive(AttemptStatus.PROVISIONING, false, now, null))
                .isEqualTo(AttemptProvisioningPhase.WAITING_FOR_DESKTOP);
        assertThat(AttemptProvisioningPhase.pendingOrActive(AttemptStatus.PROVISIONING, false, now, now))
                .isEqualTo(AttemptProvisioningPhase.ACTIVATING);
        assertThat(AttemptProvisioningPhase.pendingOrActive(AttemptStatus.PROVISIONING, true, null, null))
                .isNull();
        assertThat(AttemptProvisioningPhase.pendingOrActive(AttemptStatus.FAILED, false, null, null))
                .isNull();
    }

    @Test
    void compensationCoversReservationPresenceAndAccountingOutcomes() {
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, " cancelled ",
                new AttemptProvisioningPhase.CompensationSignals(false, false, true, false))))
                .isEqualTo(AttemptProvisioningPhase.COMPENSATION_NOT_REQUIRED);
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(false, true, true, false))))
                .isEqualTo(AttemptProvisioningPhase.COMPENSATION_CONFIRMED);
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, true))))
                .isEqualTo(AttemptProvisioningPhase.COMPENSATION_REJECTED);
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, false))))
                .isEqualTo(AttemptProvisioningPhase.COMPENSATION_PENDING);
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.STARTED, false, ChallengeCategory.NORMAL, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, false))))
                .isNull();
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, true, ChallengeCategory.NORMAL, "CANCELLED",
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, false))))
                .isNull();
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, null,
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, false))))
                .isNull();
        assertThat(AttemptProvisioningPhase.compensation(new AttemptProvisioningPhase.CompensationFacts(
                AttemptStatus.FAILED, false, ChallengeCategory.NORMAL, "OTHER",
                new AttemptProvisioningPhase.CompensationSignals(false, true, false, false))))
                .isNull();
    }

    private static AttemptResponse response(AttemptProvisioningPhase phase) {
        return new AttemptResponse(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                1, AttemptStatus.STARTED, null, null, List.of(), phase);
    }
}
