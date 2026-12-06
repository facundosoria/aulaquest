package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.entities.RestrictionConditionType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Framework-independent input for one configured restriction condition.
 * @param type condition discriminator
 * @param from inclusive opening instant
 * @param until exclusive closing instant
 * @param cohortGroupId referenced cohort group
 * @param requiredSectionId section that must be completed first
 */
public record RestrictionConditionCommand(
        RestrictionConditionType type,
        OffsetDateTime from,
        OffsetDateTime until,
        UUID cohortGroupId,
        UUID requiredSectionId) {

    /** Backward-compatible constructor for DATE and GROUP callers. */
    public RestrictionConditionCommand(RestrictionConditionType conditionType,
                                       OffsetDateTime availableFrom,
                                       OffsetDateTime availableUntil,
                                       UUID groupId) {
        this(conditionType, availableFrom, availableUntil, groupId, null);
    }
}
