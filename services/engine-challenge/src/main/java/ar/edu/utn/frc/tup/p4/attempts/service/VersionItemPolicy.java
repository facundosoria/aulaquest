package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.challenges.model.ChallengeSettings;
import ar.edu.utn.frc.tup.p4.challenges.persistence.AcademicVersions;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.ChallengeVersionEntity;

/**
 * Item rules an academic version sets on its own, before any node decision. The opening and
 * the student's item-policy read share it, so both start from the same version rules (#489).
 */
@SuppressWarnings("PMD.CommentSize")
public final class VersionItemPolicy {

    private VersionItemPolicy() {
    }

    /**
     * Item rules of a version. A version saved before item settings existed sets none, so every
     * item is allowed, as before.
     * @param version academic version
     * @return the version's item reservation rules
     */
    public static ItemReservationPolicy of(ChallengeVersionEntity version) {
        if (version.getItemsAllowed() == null
                && (version.getAllowedItemEffects() == null || version.getAllowedItemEffects().isBlank())) {
            return ItemReservationPolicy.unrestricted();
        }
        ChallengeSettings settings = AcademicVersions.definition(version).settings();
        return new ItemReservationPolicy(
                settings.itemsAllowed(),
                settings.allowedItemEffects(),
                settings.maxItemsPerAttempt());
    }
}
