package com.utn.socialnotifications.chat.directory.global;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the reconciliation of the global chat directory: once at startup when the local copy has
 * nobody to list (never filled, or every row INACTIVE), and then every night.
 * {@code app.chat.global-directory.sync-enabled=false} turns both off.
 *
 * <p>The startup pass runs on its own thread, so a slow tpi-users never delays readiness. A failed
 * pass is logged and retried at the next run; the {@code users.events} consumer keeps the copy
 * current meanwhile.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class DirectoryReconciliationJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(DirectoryReconciliationJob.class);

    /** Synchronizer. */
    private final DirectoryPersonSync sync;

    /** Whether the job runs at all. */
    private final boolean enabled;

    /**
     * Creates the job.
     *
     * @param directorySync synchronizer.
     * @param syncEnabled whether the job runs.
     */
    public DirectoryReconciliationJob(final DirectoryPersonSync directorySync,
                                      @Value("${app.chat.global-directory.sync-enabled:true}")
                                      final boolean syncEnabled) {
        this.sync = directorySync;
        this.enabled = syncEnabled;
    }

    /**
     * Fills the local copy at startup when it has nobody to list.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void fillIfEmpty() {
        if (enabled) {
            Thread.ofVirtual().name("global-directory-warm-up").start(this::reconcileIfEmpty);
        }
    }

    /**
     * Nightly full pass.
     */
    @Scheduled(cron = "${app.chat.global-directory.reconcile-cron:0 45 3 * * *}")
    public void nightly() {
        if (enabled) {
            reconcile();
        }
    }

    /**
     * Runs the pass only when the local copy has nobody to list.
     */
    void reconcileIfEmpty() {
        try {
            if (sync.hasNoActivePerson()) {
                reconcile();
            }
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not check the global chat directory at startup", ex);
        }
    }

    private void reconcile() {
        try {
            sync.reconcile();
        } catch (RuntimeException ex) {
            LOGGER.warn("Global chat directory reconciliation failed; it is retried at the next run", ex);
        }
    }
}
