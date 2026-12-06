package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.PracticalAttemptEventReceiptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.PracticalAttemptEventReceiptRepository;
import java.math.BigDecimal;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Retains known corrections when their submission fact never arrives. */
@Service
@RequiredArgsConstructor
public class DeferredCorrectionRetention {
    /** Retention outcome logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DeferredCorrectionRetention.class);
    /** A correction without a run identity cannot supersede another pending correction. */
    private static final int EXPECTED_PENDING_CORRECTIONS = 1;
    /** A compilation failure has a known zero grade. */
    private static final String COMPILATION_FAILURE_STATUS = "NO_COMPILE";

    /** Attempt metadata receiving the source correction identity. */
    private final AttemptRepository attempts;
    /** Partial academic result persistence without rewards. */
    private final AttemptCompletionService completion;
    /** Correction facts received before finalization. */
    private final PracticalAttemptEventReceiptRepository receipts;

    /** Keeps a known grade when a provisional submission expires.
     * The failed result receives no rewards without a submission fact.
     * @param attempt locked, expired attempt awaiting finalization
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void retain(AttemptEntity attempt) {
        List<PracticalAttemptEventReceiptEntity> pending = receipts.findByAttemptIdAndProcessed(attempt.getId(), false);
        if (pending.size() != EXPECTED_PENDING_CORRECTIONS) {
            if (!pending.isEmpty()) {
                LOGGER.warn("DEFERRED_PARTIAL_RESULT_AMBIGUOUS attemptId={} pendingCount={}",
                        attempt.getId(), pending.size());
            }
            return;
        }
        PracticalAttemptEventReceiptEntity correction = pending.getFirst();
        BigDecimal score = partialScore(correction);
        if (score == null) {
            return;
        }
        boolean recorded = completion.recordPartialResultForClosedAttempt(attempt.getId(), score);
        if (recorded) {
            boolean updated = false;
            if (attempt.getCorrectionId() == null && correction.getCorrectionId() != null) {
                attempt.setCorrectionId(correction.getCorrectionId());
                updated = true;
            }
            if (attempt.getRequiredMinimumsMet() == null && correction.getRequiredMinimumsMet() != null) {
                attempt.setRequiredMinimumsMet(correction.getRequiredMinimumsMet());
                updated = true;
            }
            if (updated) {
                attempts.save(attempt);
            }
        }
        correction.setProcessed(true);
        receipts.save(correction);
        LOGGER.info("DEFERRED_PARTIAL_RESULT_RETAINED attemptId={} score={} recorded={}",
                attempt.getId(), score, recorded);
    }

    private static BigDecimal partialScore(PracticalAttemptEventReceiptEntity correction) {
        if (COMPILATION_FAILURE_STATUS.equals(correction.getCorrectionStatus())) {
            return BigDecimal.ZERO;
        }
        return "COMPLETED".equals(correction.getCorrectionStatus()) ? correction.getQuality() : null;
    }
}
