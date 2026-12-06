package ar.edu.utn.frc.tup.p4.attempts.integration;

import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.shared.error.AccountingReservationException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** External operations required to open or resume an attempt. */
@SuppressWarnings("PMD.CommentSize")
public interface AttemptOpeningOperations {

    /** Checks whether Roadmap permits this student to open the node.
     * @param studentId authenticated student
     * @param courseId course context
     * @param nodeId Roadmap node
     * @return eligibility result and any denial reason
     */
    AttemptEligibility checkEligibility(UUID studentId, UUID courseId, UUID nodeId);

    /** Reads the Roadmap decision for a node without opening anything (intent PREVIEW), so Roadmap does not
     * record that the student started the node.
     * @param studentId student being read
     * @param courseId course context
     * @param nodeId Roadmap node
     * @return eligibility result and any denial reason
     */
    AttemptEligibility previewEligibility(UUID studentId, UUID courseId, UUID nodeId);

    /** Reads the dates the challenge is open on its Roadmap node.
     * @param courseId course cohort that owns the node
     * @param challengeId challenge attached to the node
     * @param nodeId Roadmap node being opened
     * @return resolved window, never null
     */
    AttemptAvailabilityWindow availabilityWindow(UUID courseId, UUID challengeId, UUID nodeId);

    /** Confirms the student Git identity for a practical workspace before any opening write.
     * @param studentId authenticated student
     * @param courseId course or cohort that owns the opening
     * @param challengeId practical challenge being opened
     * @param organizationId organization of the opening
     */
    default void requireStudentGitEligibility(UUID studentId, UUID courseId, UUID challengeId,
            UUID organizationId) {
        throw new PracticalAttemptProvisioningException("PRACTICAL_STUDENT_GIT_ELIGIBILITY_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE,
                "This opening adapter does not support the student Git preflight");
    }

    /** Reads whether Tema 04 has content for a theoretical challenge.
     * @param challengeId challenge identity
     * @param organizationId persisted organization of the challenge
     * @return whether content exists
     */
    boolean theoreticalContentExists(UUID challengeId, UUID organizationId);

    /** Reserves Accounting resources using the attempt's stable identity.
     * @param context persisted provisioning identity including life-stake flag
     * @return reservation outcome with optional life-hold ID and reserved items
     */
    ReservationOutcome reserve(AttemptProvisioningContext context);

    /** Reserves Accounting resources using the exact pinned items captured at preparation.
     * @param context persisted provisioning identity
     * @param pinnedItemInstanceIds exact item instances, empty for none, or null for legacy selection
     * @return reservation outcome with optional life-hold ID and reserved items
     */
    default ReservationOutcome reserve(AttemptProvisioningContext context, List<UUID> pinnedItemInstanceIds) {
        return reserve(context);
    }

    /** Reserves one fenced Accounting round, optionally pinning the exact items.
     * @param context persisted provisioning identity
     * @param pinnedItemInstanceIds exact item instances, empty for none, or null for legacy selection
     * @param reservationGeneration positive round, or null on the legacy path
     * @return reservation outcome with optional life-hold ID and reserved items
     */
    default ReservationOutcome reserve(AttemptProvisioningContext context, List<UUID> pinnedItemInstanceIds,
            Integer reservationGeneration) {
        return reserve(context, pinnedItemInstanceIds);
    }

    /** Releases the open Accounting round after an explicit activation refusal.
     * @param context persisted provisioning identity
     * @param reservationGeneration round being released
     * @param releaseKey identity of the release decision, reused by every retry
     * @return Accounting acknowledgement of the release
     */
    default ChallengeReservationClient.ReservationRelease releasePractical(
            AttemptProvisioningContext context, int reservationGeneration, UUID releaseKey) {
        throw new AccountingReservationException("ACCOUNTING_RELEASE_UNSUPPORTED",
                HttpStatus.SERVICE_UNAVAILABLE, "This opening adapter does not support reservation release");
    }

    /** Creates and verifies the owning content service's attempt.
     * @param context persisted provisioning identity
     */
    void provision(AttemptProvisioningContext context);

    /** Creates the Tema 05 workspace and reads its provisioning state once, without waiting.
     * @param context persisted provisioning identity
     * @return current provisioning state and optional remote failure code
     */
    PracticalWorkspaceStatus provisionPracticalAsync(AttemptProvisioningContext context);

    /** Reads Tema 05's provisioning state for an attempt without creating or waiting for it.
     * @param context persisted provisioning identity
     * @return current provisioning state and optional remote failure code
     */
    PracticalWorkspaceStatus practicalProvisioningStatus(AttemptProvisioningContext context);

    /** Applies the idempotent academic activation to the practical attempt.
     * @param context persisted provisioning identity
     * @param activationKey immutable activation identity reused by every retry
     * @param startedAt authoritative academic start
     * @param deadline authoritative academic deadline, or null when unlimited
     * @param desktopSessionId session Motor observed as currently connected, or null
     * @return the first activation applied by Tema 05
     */
    default PracticalAttemptActivationResponse activatePractical(AttemptProvisioningContext context,
            UUID activationKey, Instant startedAt, Instant deadline, String desktopSessionId) {
        throw new PracticalAttemptProvisioningException("PRACTICAL_ACTIVATION_UNSUPPORTED",
                HttpStatus.SERVICE_UNAVAILABLE,
                "This opening adapter does not support practical activation");
    }

    /** Applies the idempotent technical abort to the practical attempt.
     * @param context persisted provisioning identity
     * @param abortKey stable abort identity reused by every retry
     * @param reason stable technical reason code
     * @param detail optional human-readable detail
     * @return the abort acknowledgement
     */
    default PracticalAttemptAbortResponse abortPractical(
            AttemptProvisioningContext context, UUID abortKey, String reason, String detail) {
        throw new PracticalAttemptProvisioningException("PRACTICAL_ABORT_UNSUPPORTED",
                HttpStatus.SERVICE_UNAVAILABLE,
                "This opening adapter does not support practical abort");
    }
}
