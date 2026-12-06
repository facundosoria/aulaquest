package ar.edu.utn.frc.tup.p4.jobs;

import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseContentRepository;
import ar.edu.utn.frc.tup.p4.services.storage.ObjectStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Sweeps uploads that were never confirmed. Without it, anyone able to ask for
 * upload URLs could fill the storage with files nobody will ever read.
 */
@Component
public class PendingFileCleanupJob {

    /** How long an upload may stay unconfirmed before it is considered abandoned. */
    static final Duration RETENTION = Duration.ofHours(24);

    /** Logger; never receives keys or URLs. */
    private static final Logger LOG = LoggerFactory.getLogger(PendingFileCleanupJob.class);

    /** Content persistence. */
    private final CourseContentRepository files;

    /** Object storage. */
    private final ObjectStorageService storage;

    /**
     * @param fileRepository files persistence
     * @param objectStorage object storage
     */
    public PendingFileCleanupJob(CourseContentRepository fileRepository, ObjectStorageService objectStorage) {
        this.files = fileRepository;
        this.storage = objectStorage;
    }

    /**
     * Runs hourly. A row is only removed once its object is gone, so a storage
     * outage leaves it for the next run instead of losing track of the object.
     *
     * @return how many abandoned uploads were removed
     */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT5M")
    public int sweep() {
        LocalDateTime cutoff = LocalDateTime.now().minus(RETENTION);
        List<CourseContent> abandoned = files.findByStatusAndCreatedDatetimeBefore(
                CourseContentStatus.PENDING, cutoff);
        int removed = 0;
        for (CourseContent file : abandoned) {
            try {
                storage.delete(file.getObjectKey());
                files.delete(file);
                removed++;
            } catch (ResponseStatusException e) {
                LOG.warn("Could not remove an abandoned upload, it will be retried");
            } catch (OptimisticLockingFailureException e) {
                LOG.warn("A concurrent update occurred while removing an abandoned upload, skipping");
            }
        }
        List<CourseContent> abandonedReplacements = files
                .findByPendingObjectKeyIsNotNullAndPendingUploadDatetimeBefore(cutoff);
        for (CourseContent file : abandonedReplacements) {
            try {
                storage.delete(file.getPendingObjectKey());
                file.clearPendingReplacement();
                files.save(file);
                removed++;
            } catch (ResponseStatusException e) {
                LOG.warn("Could not remove an abandoned replacement upload, it will be retried");
            } catch (OptimisticLockingFailureException e) {
                LOG.warn("A concurrent update occurred while cleaning an abandoned replacement, skipping");
            }
        }
        if (removed > 0) {
            LOG.info("Removed {} abandoned uploads", removed);
        }
        return removed;
    }
}
