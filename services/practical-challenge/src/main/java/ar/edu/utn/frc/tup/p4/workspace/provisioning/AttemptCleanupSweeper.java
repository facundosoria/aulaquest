package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptTechnicalAbortService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/**
 * Safety net of the pending lifecycle: it turns an expired preparation, an
 * expired absolute deadline or an expired desktop wait into a durable technical
 * abort, and processes the durable repository cleanups. It runs on the
 * provisioning scheduler, never the default one. Every transition is
 * idempotent and fenced, so repeated or concurrent sweeps are safe.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptCleanupSweeper {

    /** Attempts. */
    private final AttemptJpaRepository attempts;

    /** Provisioning configuration. */
    private final AttemptProvisioningProperties properties;

    /** Assessment configuration, source of the existing session credential TTL. */
    private final AssessmentProperties assessmentProperties;

    /** Terminal technical abort pipeline. */
    private final AttemptTechnicalAbortService aborts;

    /** Safe repository cleanup. */
    private final AttemptCleanupService cleanups;

    /** Time source. */
    private final Clock clock;

    /**
     * Expires the pending attempts and processes the due cleanups. It never
     * throws: a failed sweep is logged and the next one tries again.
     * @return how many rows this sweep changed
     */
    @Scheduled(initialDelayString = "${app.attempts.provisioning.sweeper-interval:15s}",
            fixedDelayString = "${app.attempts.provisioning.sweeper-interval:15s}",
            scheduler = AttemptProvisioningConfiguration.SWEEPER_SCHEDULER)
    public int sweep() {
        try {
            Instant now = clock.instant();
            int changed = expirePreparations(now);
            changed += expireDesktopWaits(now);
            changed += processCleanups(now);
            return changed;
        } catch (RuntimeException failure) {
            log.error("The attempt lifecycle sweep failed; it will run again", failure);
            return 0;
        }
    }

    private int expirePreparations(Instant now) {
        Instant cutoff = now.minus(properties.getMaxPreparation());
        List<String> expired = attempts.findExpiredPreparationIds(ProvisioningStatus.PROVISIONING, cutoff,
                window());
        int changed = 0;
        for (String attemptId : expired) {
            AttemptEntity attempt = attempts.findById(attemptId).orElse(null);
            String reason = attempt != null && attempt.getAbsoluteDeadline() != null
                    && !now.isBefore(attempt.getAbsoluteDeadline())
                            ? AttemptTechnicalAbortService.ABSOLUTE_DEADLINE_BEFORE_ACTIVATION
                            : AttemptTechnicalAbortService.PREPARATION_TIMEOUT;
            if (aborts.abortExpired(attemptId, reason, "preparation-limit-expired").isPresent()) {
                changed++;
            }
        }
        return changed;
    }

    private int expireDesktopWaits(Instant now) {
        Instant readyCutoff = now.minus(assessmentProperties.session().tokenTtl());
        List<String> expired = attempts.findExpiredDesktopWaitIds(ProvisioningStatus.READY, now, readyCutoff,
                window());
        int changed = 0;
        for (String attemptId : expired) {
            AttemptEntity attempt = attempts.findById(attemptId).orElse(null);
            String reason = attempt != null && attempt.getAbsoluteDeadline() != null
                    && !now.isBefore(attempt.getAbsoluteDeadline())
                            ? AttemptTechnicalAbortService.ABSOLUTE_DEADLINE_BEFORE_ACTIVATION
                            : AttemptTechnicalAbortService.DESKTOP_WAIT_LIFETIME_EXPIRED;
            if (aborts.abortExpired(attemptId, reason, "desktop-wait-lifetime-expired").isPresent()) {
                changed++;
            }
        }
        return changed;
    }

    private int processCleanups(Instant now) {
        List<String> due = attempts.findDueForCleanup(AttemptEntity.CLEANUP_PENDING, now, window());
        int changed = 0;
        for (String attemptId : due) {
            AttemptCleanupService.Outcome outcome = cleanups.cleanup(attemptId);
            if (outcome != AttemptCleanupService.Outcome.NOT_ATTEMPTED) {
                changed++;
            }
        }
        return changed;
    }

    private PageRequest window() {
        return PageRequest.of(0, Math.max(1, properties.getCleanupBatchSize()));
    }
}
