package ar.edu.utn.frc.tup.p4.attempts.service.experience;

import ar.edu.utn.frc.tup.p4.attempts.model.ReservedItemSnapshot;
import ar.edu.utn.frc.tup.p4.attempts.model.experience.Xp;
import java.util.List;
import java.util.Objects;

/** Applies the frozen Accounting item effects to an awarded amount. */
public final class ExperienceItems {

    private ExperienceItems() {
    }

    /** Applies the equipped effects in listed order, one XP multiplier at most.
     * Coin, defensive and neutral effects change no experience.
     * @param base amount before the effects
     * @param items equipped effects, null when the attempt has none
     * @return amount after the effects
     */
    public static Xp apply(Xp base, List<ReservedItemSnapshot> items) {
        Objects.requireNonNull(base, "base");
        if (items == null) {
            return base;
        }
        Xp result = base;
        boolean multiplierApplied = false;
        for (ReservedItemSnapshot item : items) {
            if (item != null && shouldApply(item, multiplierApplied)) {
                result = Xp.of(item.applyExperience(result.points()));
                if (item.type().isExperienceMultiplier()) {
                    multiplierApplied = true;
                }
            }
        }
        return result;
    }

    /** Finds the equipped experience multiplier that explains the item step.
     * @param items equipped effects, null when the attempt has none
     * @return the first experience multiplier, or null when none is equipped
     */
    static ReservedItemSnapshot firstMultiplier(List<ReservedItemSnapshot> items) {
        if (items == null) {
            return null;
        }
        return items.stream()
                .filter(Objects::nonNull)
                .filter(item -> item.type().isExperienceMultiplier())
                .findFirst()
                .orElse(null);
    }

    private static boolean shouldApply(ReservedItemSnapshot item, boolean multiplierApplied) {
        return !item.type().isExperienceMultiplier() || !multiplierApplied;
    }
}
