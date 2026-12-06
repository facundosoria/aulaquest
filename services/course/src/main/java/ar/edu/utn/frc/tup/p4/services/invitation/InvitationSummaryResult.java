package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;

import java.util.Map;

/**
 * How the invitations of a cohort stand.
 * @param total active entries of the roster
 * @param counts entries per status, zero for the statuses without entries
 * @param expiredCount entries still waiting whose link already expired
 * @param registrationAlertDays days the cohort waits before alerting the professor
 * @param unfinishedAfterAlertDays students who did not finish after those days
 */
public record InvitationSummaryResult(
        long total,
        Map<InvitationStatus, Long> counts,
        long expiredCount,
        int registrationAlertDays,
        long unfinishedAfterAlertDays) {
}
