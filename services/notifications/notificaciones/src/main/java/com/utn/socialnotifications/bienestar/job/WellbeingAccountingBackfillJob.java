package com.utn.socialnotifications.bienestar.job;

import com.utn.socialnotifications.bienestar.model.WellbeingSignals;
import com.utn.socialnotifications.bienestar.port.AccountingAccountPort;
import com.utn.socialnotifications.bienestar.port.AccountingAccountSnapshot;
import com.utn.socialnotifications.bienestar.repository.WellbeingSignalsRepository;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesLimitService;
import com.utn.socialnotifications.bienestar.service.WellbeingSignalService;
import com.utn.socialnotifications.chat.course.service.CourseProjectionService;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Recoveries the lives of students whose balance predates the Accounting consumer.
 *
 * <p>The event stream carries the balance from now on. This job covers the gap for pairs that never
 * received a lives signal, for example because they were enrolled before the deployment. It never
 * overwrites a pair that already has a balance.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class WellbeingAccountingBackfillJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(WellbeingAccountingBackfillJob.class);

    /** Signals store. */
    private final WellbeingSignalsRepository signalsRepository;

    /** Accounting account reader. */
    private final AccountingAccountPort accounting;

    /** Signal ingestion. */
    private final WellbeingSignalService signalService;

    /** Effective lives ceiling per course. */
    private final WellbeingLivesLimitService livesLimitService;

    /** Course projections. */
    private final CourseProjectionService courseProjectionService;

    /** Clock. */
    private final Clock clock;

    /** Whether the backfill runs. */
    private final boolean enabled;

    /**
     * Creates the job.
     *
     * @param signals signals store.
     * @param accountingPort Accounting account reader.
     * @param service signal ingestion.
     * @param livesLimit course lives ceiling cache.
     * @param courseProjections course projections.
     * @param serviceClock clock.
     * @param backfillEnabled whether the backfill runs.
     */
    public WellbeingAccountingBackfillJob(
            final WellbeingSignalsRepository signals,
            final AccountingAccountPort accountingPort,
            final WellbeingSignalService service,
            final WellbeingLivesLimitService livesLimit,
            final CourseProjectionService courseProjections,
            final Clock serviceClock,
            @Value("${app.bienestar.accounting-backfill.enabled:false}") final boolean backfillEnabled) {
        this.signalsRepository = signals;
        this.accounting = accountingPort;
        this.signalService = service;
        this.livesLimitService = livesLimit;
        this.courseProjectionService = courseProjections;
        this.clock = serviceClock;
        this.enabled = backfillEnabled;
    }

    /**
     * Backfills the pairs that still have no lives signal.
     */
    @Scheduled(cron = "${app.bienestar.accounting-backfill.cron:0 30 3 * * *}")
    public void backfill() {
        if (!enabled) {
            return;
        }
        int recovered = 0;
        for (final WellbeingSignals signals : signalsRepository.findByActiveTrue()) {
            if (signals.getLivesUpdatedAt() != null && signals.getNeverLostLife() != null) {
                continue;
            }
            try {
                final Optional<UUID> organization = courseProjectionService.ownerOf(signals.getCourseId());
                if (organization.isEmpty()) {
                    LOGGER.warn("Could not backfill lives for student {} in course {}: "
                            + "the course is not projected", signals.getStudentId(), signals.getCourseId());
                    continue;
                }
                final Optional<AccountingAccountSnapshot> snapshot =
                        accounting.accountFor(signals.getCourseId(), organization.get(),
                                signals.getStudentId());
                if (snapshot.isPresent() && snapshot.get().currentLives() != null) {
                    final int current = snapshot.get().currentLives();
                    final Integer max = livesLimitService.maxLives(signals.getCourseId(),
                            organization.get()).orElse(null);
                    signalService.recordLivesSignal(signals.getStudentId(), signals.getCourseId(), current,
                            max, snapshot.get().neverLostALife(), clock.instant());
                    recovered++;
                }
            } catch (RuntimeException unavailable) {
                LOGGER.warn("Could not backfill lives for student {} in course {}: {}",
                        signals.getStudentId(), signals.getCourseId(), unavailable.getMessage());
            }
        }
        LOGGER.info("Recovered lives for {} wellbeing pairs", recovered);
    }
}
