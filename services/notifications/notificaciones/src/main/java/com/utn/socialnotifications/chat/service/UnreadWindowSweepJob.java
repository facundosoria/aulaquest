package com.utn.socialnotifications.chat.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically closes unread notification windows.
 */
@Component
public class UnreadWindowSweepJob {

    /** Window service. */
    private final UnreadWindowService window_service;

    /**
     * Creates the job.
     *
     * @param service window service.
     */
    public UnreadWindowSweepJob(final UnreadWindowService service) {
        this.window_service = service;
    }

    /**
     * Closes windows whose configured time elapsed.
     */
    @Scheduled(fixedDelayString = "${app.chat.unread_window.sweep_ms:60000}")
    public void sweep() {
        window_service.expire_overdue();
    }
}
