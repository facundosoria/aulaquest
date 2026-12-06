package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Base;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.Revision;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustment;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.GradeAdjustmentOrigin;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.domain.exception.GradeAdjustmentConflictException;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.SanctionCandidate;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;

/**
 * Appends the automatic 0.00 revision of an attempt whose capture was proven disabled.
 *
 * <p>The revision is appended once: an attempt that ever had an INTEGRITY revision is never sanctioned again,
 * even when a professor reverted it with a manual adjustment. An attempt the Motor grades by hand
 * ({@code MANUAL} or {@code MIXED}) keeps only the signal, and one with no final correction waits.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class IntegritySanctionService {

    /** Actor recorded for the revisions the platform appends on its own. */
    public static final String SYSTEM_ACTOR = "system:integrity-sanction";

    /** Grading modes whose grade the teacher sets in the Motor, never adjusted by the platform. */
    private static final Set<String> MOTOR_GRADED_MODES = Set.of("MANUAL", "MIXED");

    /** Grade of the sanction. */
    private static final BigDecimal SANCTION_QUALITY = new BigDecimal("0.00");

    /** Revisions of the grade. */
    private final AttemptGradeAdjustmentService adjustments;

    /** Persistence of the adjustments. */
    private final AttemptGradeAdjustmentRepository repository;

    /**
     * Creates the service.
     * @param adjustmentService the grade revisions
     * @param adjustmentRepository persistence of the adjustments
     */
    public IntegritySanctionService(AttemptGradeAdjustmentService adjustmentService,
            AttemptGradeAdjustmentRepository adjustmentRepository) {
        this.adjustments = adjustmentService;
        this.repository = adjustmentRepository;
    }

    /**
     * Appends the sanction of one attempt, under the attempt lock.
     * @param candidate the attempt and its first firm capture-disabled event
     * @return the revision, or empty when the attempt was already sanctioned, is graded by hand or has no final
     *         correction yet
     */
    @Transactional
    public Optional<GradeAdjustment> sanction(SanctionCandidate candidate) {
        String attemptId = candidate.attemptId();
        if (repository.findGradingMode(attemptId).filter(MOTOR_GRADED_MODES::contains).isPresent()) {
            return Optional.empty();
        }
        Base base;
        try {
            base = adjustments.beginRevision(attemptId);
        } catch (GradeAdjustmentConflictException noFinalCorrection) {
            return Optional.empty();
        }
        if (repository.hasIntegrityRevision(attemptId)) {
            return Optional.empty();
        }
        String reason = "Capture extension disabled (" + candidate.reason() + ") at " + candidate.at();
        return Optional.of(adjustments.appendRevision(attemptId, SYSTEM_ACTOR, base,
                new Revision(SANCTION_QUALITY, reason, null, GradeAdjustmentOrigin.INTEGRITY, null, false)));
    }
}
