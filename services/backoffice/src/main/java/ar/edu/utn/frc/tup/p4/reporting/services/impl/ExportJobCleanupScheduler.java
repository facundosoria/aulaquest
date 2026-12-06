package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.entities.ExportStatus;
import ar.edu.utn.frc.tup.p4.reporting.repositories.ExportJobRepository;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/**
 * Periodic cleanup scheduler that purges expired export jobs.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ExportJobCleanupScheduler {

    /** Repository managing export jobs. */
    private final ExportJobRepository exportJobRepository;

    /** Internal organization-wide scope for maintenance. */
    private final TenantContext tenantContext;

    /**
     * Periodically finds expired export jobs and purges content via bulk update.
     */
    @Scheduled(cron = "${app.reports.export-cleanup-cron:0 0 * * * *}")
    @SchedulerLock(name = "exportCleanup", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1M")
    @Transactional
    public void purgeExpiredJobs() {
        tenantContext.applySystemScope();
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        final int purgedCount = exportJobRepository.purgeAllExpiredJobs(ExportStatus.COMPLETED, now);
        if (purgedCount > 0) {
            log.info("Purged binary content for {} expired export jobs", purgedCount);
        }
    }
}
