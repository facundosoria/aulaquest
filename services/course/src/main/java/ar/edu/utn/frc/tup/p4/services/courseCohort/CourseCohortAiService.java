package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.ActiveCalibration;
import ar.edu.utn.frc.tup.p4.clients.ActiveCalibrationClient;
import ar.edu.utn.frc.tup.p4.entities.CalibrationStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Decides and applies the AI toggle of a cohort. The remote calibration check
 * happens before the transaction; the database write runs inside the template.
 */
@Service
public class CourseCohortAiService {

    /** Reads the calibration in force from LLM Evaluation. */
    private final ActiveCalibrationClient activeCalibrationClient;

    /** Runs the database write after the remote check. */
    private final TransactionTemplate transactions;

    /**
     * Creates the collaborator.
     *
     * @param calibrationClient reads the active calibration from LLM Evaluation
     * @param transactionTemplate transaction template for the write phase
     */
    public CourseCohortAiService(ActiveCalibrationClient calibrationClient,
                                 TransactionTemplate transactionTemplate) {
        this.activeCalibrationClient = calibrationClient;
        this.transactions = transactionTemplate;
    }

    /**
     * Resolves what the toggle has to do without opening a transaction.
     *
     * @param cohort current cohort state
     * @param requested requested AI usage, possibly null
     * @return the action to apply
     */
    public AiDecision decide(CourseCohort cohort, Boolean requested) {
        if (CohortAiRules.isTurningOff(cohort, requested)) {
            return new AiDecision(AiAction.DISABLE, null);
        }
        if (!CohortAiRules.isTurningOn(cohort, requested)) {
            return new AiDecision(AiAction.NONE, null);
        }
        Optional<ActiveCalibration> active;
        try {
            active = activeCalibrationClient.findActive(cohort.getId(), cohort.getOrganizationId());
        } catch (CalibrationStatusException unverifiable) {
            // A pending request stays as it is: an unreachable LLM must not
            // block an unrelated edit that resends ai_enabled=true.
            if (cohort.getAiRequestedAt() != null) {
                return new AiDecision(AiAction.NONE, null);
            }
            throw unverifiable;
        }
        return active.map(calibration -> new AiDecision(AiAction.ACTIVATE, calibration))
                .orElseGet(() -> new AiDecision(AiAction.REQUEST, null));
    }

    /**
     * Revalidates the decision against the locked cohort; newer events win.
     * @param cohort current locked state
     * @param decision decision from the snapshot
     * @param decidedAt moment the HTTP decision started
     * @return decision to apply
     */
    public AiDecision revalidate(CourseCohort cohort, AiDecision decision, Instant decidedAt) {
        boolean newerEvent = cohort.getCalibrationEventAt() != null
                && decidedAt != null
                && cohort.getCalibrationEventAt().isAfter(decidedAt);
        boolean superseded = (decision.action() == AiAction.ACTIVATE
                && (newerEvent || isStale(cohort, decision.calibration())))
                || (decision.action() == AiAction.REQUEST && newerEvent);
        if (!superseded) {
            return decision;
        }
        // A newer event already projected the truth. The teacher asked for AI,
        // so an APPROVED cohort turns it on and a PENDING one records the request.
        return cohort.getCalibrationStatus() == CalibrationStatus.APPROVED
                ? new AiDecision(AiAction.ENABLE, null)
                : new AiDecision(AiAction.REQUEST, null);
    }

    private boolean isStale(CourseCohort cohort, ActiveCalibration calibration) {
        return cohort.getCalibrationEventAt() != null
                && calibration.activatedAt() != null
                && calibration.activatedAt().isBefore(cohort.getCalibrationEventAt());
    }

    /**
     * Applies the resolved decision to the cohort.
     *
     * @param cohort cohort to update
     * @param decision action to apply
     * @param actingUserId teacher performing the change
     */
    public void apply(CourseCohort cohort, AiDecision decision, UUID actingUserId) {
        switch (decision.action()) {
            case DISABLE -> CohortAiRules.disable(cohort);
            case ENABLE -> CohortAiRules.enable(cohort);
            case ACTIVATE -> {
                CohortAiRules.applyVerifiedCalibration(cohort, decision.calibration());
                cohort.setCalibrationCheckedAt(Instant.now());
            }
            case REQUEST -> {
                CohortAiRules.requestAi(cohort, actingUserId, Instant.now());
                cohort.setCalibrationCheckedAt(Instant.now());
            }
            case NONE -> { }
            default -> throw new IllegalStateException("Unsupported AI action: " + decision.action());
        }
    }

    /**
     * Runs a database write inside a transaction.
     *
     * @param work write to execute
     * @param <T> result type
     * @return result of the write
     */
    public <T> T inTransaction(Supplier<T> work) {
        return transactions.execute(status -> work.get());
    }

    /** Actions the AI toggle can apply. */
    public enum AiAction {
        /** No AI change. */
        NONE,
        /** Turn AI off. */
        DISABLE,
        /** Turn AI on over a calibration a newer event already approved. */
        ENABLE,
        /** Apply a calibration verified synchronously. */
        ACTIVATE,
        /** Record the teacher request. */
        REQUEST
    }

    /**
     * Action resolved for the toggle.
     *
     * @param action action to apply
     * @param calibration calibration verified synchronously, when applicable
     */
    public record AiDecision(AiAction action, ActiveCalibration calibration) {
    }
}
