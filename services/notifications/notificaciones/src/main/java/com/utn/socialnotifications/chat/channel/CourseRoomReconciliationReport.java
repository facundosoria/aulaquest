package com.utn.socialnotifications.chat.channel;

import java.util.List;
import java.util.UUID;

/**
 * What one pass over the active courses did (HU3/29, T05).
 *
 * <p>On a dry run nothing was written: {@code created} and {@code realigned} then count the rooms a real run
 * would create and the rooms whose members it would change.</p>
 *
 * @param dryRun whether the pass only looked.
 * @param processed active courses visited.
 * @param created rooms created (or that would be created on a dry run).
 * @param realigned courses that had their room but whose members differed from the roster.
 * @param skipped courses whose room existed and whose members already matched the roster.
 * @param failed courses that could not be processed.
 * @param failures the failed courses, with a short reason each, for audit.
 */
@SuppressWarnings("PMD.CommentSize")
public record CourseRoomReconciliationReport(boolean dryRun, int processed, int created, int realigned,
                                             int skipped, int failed, List<Failure> failures) {

    /**
     * A course the pass could not process.
     *
     * @param courseId course (cohort) identifier.
     * @param reason exception type and message, short and free of user data.
     */
    public record Failure(UUID courseId, String reason) {
    }
}
