package ar.edu.utn.frc.tup.p4.shared.domain.enums;

import java.time.LocalDateTime;

/**
 * Truthful phase of an asynchronous practical opening.
 *
 * <p>The academic timer has not started while the phase is one of the preparation phases. A
 * technical failure is not an academic failure; its compensation phase says whether anything had
 * to be restored. The pending phases are derived from persisted checkpoints, never from a client
 * signal.
 */
@SuppressWarnings("PMD.CommentSize")
public enum AttemptProvisioningPhase {
    /** The workspace is still being prepared, or its preparation has not been requested yet. */
    PREPARING_WORKSPACE,
    /** The workspace is READY and a desktop-backed attempt waits for a live authenticated session. */
    WAITING_FOR_DESKTOP,
    /** Both signals were validated and the remote activation is in progress or being reconciled. */
    ACTIVATING,
    /** The attempt is academically started. */
    ACTIVE,
    /** Nothing was reserved, so there is no compensation to confirm. */
    COMPENSATION_NOT_REQUIRED,
    /** A reservation may exist and its release has not been confirmed yet. */
    COMPENSATION_PENDING,
    /** Accounting confirmed the release of the technical closure. */
    COMPENSATION_CONFIRMED,
    /** Accounting permanently rejected the compensation; it stays unresolved, never reported as paid. */
    COMPENSATION_REJECTED;

    /**
     * Phase of an attempt that is still pending or already active.
     *
     * @param status lifecycle status
     * @param countsTowardBudget asynchronous opening marker
     * @param workspaceReadyAt moment the workspace was first observed READY, or null
     * @param activationStartedAt decided start while its ACK is pending, or null
     * @return the pending or active phase, or null for a status this enum does not describe
     */
    public static AttemptProvisioningPhase pendingOrActive(AttemptStatus status, Boolean countsTowardBudget,
            LocalDateTime workspaceReadyAt, LocalDateTime activationStartedAt) {
        if (status == AttemptStatus.STARTED && Boolean.TRUE.equals(countsTowardBudget)) {
            return ACTIVE;
        }
        if (status != AttemptStatus.PROVISIONING || !Boolean.FALSE.equals(countsTowardBudget)) {
            return null;
        }
        if (activationStartedAt != null) {
            return ACTIVATING;
        }
        return workspaceReadyAt != null ? WAITING_FOR_DESKTOP : PREPARING_WORKSPACE;
    }

    /**
     * Signals of a cancelled attempt used to derive its compensation phase.
     *
     * @param staffAnnulled whether a staff member annulled the attempt
     * @param reservationRecorded whether a reservation was requested or confirmed
     * @param confirmed whether Accounting confirmed the closure
     * @param rejected whether Accounting rejected the closure
     */
    public record CompensationSignals(boolean staffAnnulled, boolean reservationRecorded,
            boolean confirmed, boolean rejected) {
    }

    /**
     * Facts of a cancelled attempt used to derive its compensation phase.
     *
     * @param status lifecycle status
     * @param countsTowardBudget asynchronous opening marker
     * @param category attempt category
     * @param closureReason persisted closure reason
     * @param signals reservation and acknowledgement signals
     */
    public record CompensationFacts(AttemptStatus status, Boolean countsTowardBudget,
            ChallengeCategory category, String closureReason, CompensationSignals signals) {
    }

    /**
     * Compensation phase of a technically cancelled attempt.
     *
     * <p>An attempt that never requested a reservation has nothing to compensate, whatever the
     * closure event acknowledgement says. Otherwise the recorded acknowledgement or rejection
     * decides between confirmed, rejected and still pending. A staff annulment is not a technical
     * cancellation: it released the budget deliberately and has no compensation phase. A real
     * Accounting release-reconciliation debt is reported by the detail mapper before consulting
     * this enum, so it remains visible even for a staff annulment.
     *
     * @param facts cancellation facts
     * @return the compensation phase, or null when this is not a technical cancellation
     */
    public static AttemptProvisioningPhase compensation(CompensationFacts facts) {
        if (facts.status() != AttemptStatus.FAILED || !Boolean.FALSE.equals(facts.countsTowardBudget())
                || facts.signals().staffAnnulled()
                || facts.closureReason() == null
                || !"CANCELLED".equalsIgnoreCase(facts.closureReason().trim())) {
            return null;
        }
        if (facts.category() == ChallengeCategory.RECOVERY
                || !facts.signals().reservationRecorded()) {
            return COMPENSATION_NOT_REQUIRED;
        }
        if (facts.signals().confirmed()) {
            return COMPENSATION_CONFIRMED;
        }
        if (facts.signals().rejected()) {
            return COMPENSATION_REJECTED;
        }
        return COMPENSATION_PENDING;
    }
}
