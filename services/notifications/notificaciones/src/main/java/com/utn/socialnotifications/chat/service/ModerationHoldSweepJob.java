package com.utn.socialnotifications.chat.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically discards pending moderation holds that never resolved.
 */
@Component
public class ModerationHoldSweepJob {

    /** Hold service. */
    private final ModerationHoldService holdService;

    /**
     * Creates the job.
     *
     * @param service hold service.
     */
    public ModerationHoldSweepJob(final ModerationHoldService service) {
        this.holdService = service;
    }

    /**
     * Registers overdue holds as expired.
     */
    @Scheduled(fixedDelayString = "${app.chat.moderation.hold-sweep-ms:60000}")
    public void sweep() {
        holdService.expireOverdue();
    }
}
