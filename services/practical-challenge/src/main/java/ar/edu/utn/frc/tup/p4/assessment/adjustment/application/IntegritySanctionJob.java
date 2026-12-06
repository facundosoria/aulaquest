package ar.edu.utn.frc.tup.p4.assessment.adjustment.application;

import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository;
import ar.edu.utn.frc.tup.p4.assessment.adjustment.infrastructure.AttemptGradeAdjustmentRepository.SanctionCandidate;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically gives the 0.00 grade to the attempts whose capture was proven disabled.
 *
 * <p>Every candidate carries the organization of its own attempt row and is sanctioned on its own, so a
 * failure of one never stops the others and no query crosses organizations. The job reads persisted rows
 * only, so it needs no request context. The tables exist only where Flyway runs, so it is registered by default
 * only when {@code spring.flyway.enabled} is true; {@code app.integrity-sanction.enabled} overrides it;
 * {@code app.integrity-sanction.interval} and {@code app.integrity-sanction.batch-size} tune it.
 */
@Slf4j
@Component
@ConditionalOnExpression("${app.integrity-sanction.enabled:${spring.flyway.enabled:false}}")
@SuppressWarnings("PMD.CommentSize")
public class IntegritySanctionJob {

    /** Finds the candidates. */
    private final AttemptGradeAdjustmentRepository repository;

    /** Appends the sanction of one attempt. */
    private final IntegritySanctionService sanctions;

    /** Most candidates handled in one run. */
    private final int batchSize;

    /**
     * Creates the job.
     * @param adjustmentRepository finds the candidates
     * @param sanctionService appends the sanction
     * @param size most candidates per run
     */
    public IntegritySanctionJob(AttemptGradeAdjustmentRepository adjustmentRepository,
            IntegritySanctionService sanctionService,
            @Value("${app.integrity-sanction.batch-size:50}") int size) {
        this.repository = adjustmentRepository;
        this.sanctions = sanctionService;
        this.batchSize = size;
    }

    /**
     * Runs one pass; one failing attempt never stops the others.
     * @return how many attempts were sanctioned
     */
    @Scheduled(initialDelayString = "${app.integrity-sanction.initial-delay:PT30S}",
            fixedDelayString = "${app.integrity-sanction.interval:PT60S}")
    @SuppressWarnings("PMD.AvoidCatchingGenericException")
    public int run() {
        int applied = 0;
        for (SanctionCandidate candidate : repository.findSanctionCandidates(batchSize)) {
            try {
                if (sanctions.sanction(candidate).isPresent()) {
                    applied++;
                    log.info("Attempt {} (organization {}) got the integrity 0.00 for a disabled capture",
                            candidate.attemptId(), candidate.organizationId());
                }
            } catch (RuntimeException failure) {
                log.error("Integrity sanction of attempt {} (organization {}) failed: {}", candidate.attemptId(),
                        candidate.organizationId(), failure.toString());
            }
        }
        return applied;
    }
}
