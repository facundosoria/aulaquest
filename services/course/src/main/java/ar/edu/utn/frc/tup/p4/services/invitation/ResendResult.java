package ar.edu.utn.frc.tup.p4.services.invitation;

import ar.edu.utn.frc.tup.p4.entities.InvitationStatus;

import java.util.List;
import java.util.UUID;

/**
 * What came of asking to invite entries again.
 * @param resent entries that were invited again
 * @param rejected entries that could not be, with the reason
 */
public record ResendResult(int resent, List<Rejected> rejected) {

    /**
     * An entry that was not invited again.
     * @param rosterEntryId entry that was asked for
     * @param status status it was in, null when it is not in the cohort
     * @param reason why it was not invited again
     */
    public record Rejected(UUID rosterEntryId, InvitationStatus status, String reason) {
    }
}
