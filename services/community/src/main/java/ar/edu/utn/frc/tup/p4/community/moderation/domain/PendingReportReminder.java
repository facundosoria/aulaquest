package ar.edu.utn.frc.tup.p4.community.moderation.domain;

import java.util.UUID;

/**
 * One designated moderator's pending report summary for a cohort.
 *
 * @param cohortId cohort whose tray has pending reports
 * @param recipientUserId current designated moderator
 * @param pendingCount number of pending reports
 */
public record PendingReportReminder(UUID cohortId, UUID recipientUserId, long pendingCount) {
}
