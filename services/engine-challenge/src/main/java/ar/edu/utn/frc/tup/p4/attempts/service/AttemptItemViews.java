package ar.edu.utn.frc.tup.p4.attempts.service;

import ar.edu.utn.frc.tup.p4.attempts.model.ItemEffect;
import ar.edu.utn.frc.tup.p4.attempts.model.StoredItems;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ReservedItemResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Items of an attempt as the student sees them (issue #407), read from what the opening stored:
 * {@code used_items} keeps the reserved instances and {@code item_effects} their effects, both in
 * the order Accounting reported them.
 */
@SuppressWarnings("PMD.CommentSize")
final class AttemptItemViews {
    private AttemptItemViews() {
    }

    /**
     * Items Accounting reserved for the attempt, with their effect.
     *
     * <p>The instances are stored once each, while every reported effect is kept, even two for
     * the same instance, and an effect Accounting did not report is dropped. So the two lists pair
     * by position only when they have the same length; otherwise the effects are left unknown
     * instead of guessed, because a positional match could give an item another item's effect.
     *
     * @param attempt attempt as stored
     * @return reserved items in reservation order, empty when none was reserved
     */
    static List<ReservedItemResponse> reserved(AttemptEntity attempt) {
        if (attempt.getReservedItemSnapshot() != null) {
            return attempt.getReservedItemSnapshot().stream()
                    .map(item -> new ReservedItemResponse(item.itemInstanceId(), item.effect(), item.multiplier()))
                    .toList();
        }
        List<UUID> ids = itemIds(attempt.getUsedItems());
        List<String> effects = StoredItems.effects(attempt.getItemEffects());
        boolean paired = effects.size() == ids.size();
        List<ReservedItemResponse> items = new ArrayList<>(ids.size());
        for (int index = 0; index < ids.size(); index++) {
            items.add(new ReservedItemResponse(ids.get(index), paired ? effects.get(index) : null));
        }
        return List.copyOf(items);
    }

    /**
     * Whether the attempt has a life at stake (issue #491), with the closure's rule: a life hold
     * that survives in an exam is never settled ({@code AttemptClosureEventAssembler}), and
     * Accounting releases the hold of an LLM or recovery attempt without discounting it.
     *
     * @param attempt attempt as stored
     * @return true when the closure would discount a life on a failure
     */
    static boolean lifeAtStake(AttemptEntity attempt) {
        return attempt.getLifeHoldId() != null
                && !attempt.isExam()
                && attempt.getCategory() != ChallengeCategory.LLM
                && attempt.getCategory() != ChallengeCategory.RECOVERY;
    }

    /**
     * Item instances that lost a use when Accounting settled the attempt (issue #476).
     *
     * <p>The closure event lists every reserved item and Accounting decides which ones it spends,
     * so this mirrors its settlement instead of repeating that list. The rules come from Accounting's
     * {@code ChallengeAttemptSettler} (shields: {@code unspentShields}) and its handling of
     * {@code CHALLENGE_ABORTED}; check them there when the settlement changes. An attempt closed without a
     * verdict gets every item back, and so does a recovery attempt. A completed attempt spends its
     * items, except a shield, which only spends a use on a failure with a life at stake: a life
     * hold that is not an LLM attempt's. An item whose effect is unknown is reported as spent,
     * because it cannot be told apart from a shield.
     *
     * @param attempt attempt as stored
     * @param verdict verdict the attempt closed with, null when it has none
     * @return consumed item instances in reservation order, empty while the attempt is open
     */
    static List<UUID> consumed(AttemptEntity attempt, AcademicResultStatus verdict) {
        if (attempt.getStatus() != AttemptStatus.COMPLETED || attempt.getCategory() == ChallengeCategory.RECOVERY) {
            return List.of();
        }
        boolean shieldSpent = verdict == AcademicResultStatus.FAILED
                && attempt.getLifeHoldId() != null
                && attempt.getCategory() != ChallengeCategory.LLM;
        return reserved(attempt).stream()
                .filter(item -> shieldSpent || ItemEffect.fromString(item.itemEffect()) != ItemEffect.ABSORB_FAILURE)
                .map(ReservedItemResponse::itemInstanceId)
                .toList();
    }

    private static List<UUID> itemIds(String stored) {
        return StoredItems.ids(stored).stream().map(UUID::fromString).toList();
    }
}
