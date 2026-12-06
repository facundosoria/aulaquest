package ar.edu.utn.frc.tup.p4.models.goals;

import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import lombok.Builder;

/**
 * Value object representing the immutable copied reward item snapshot
 * for a collective goal (D27, D28, US-9465).
 *
 * @param sourceOfferId original course catalog offer id if copied from an offer
 * @param templateId base template identifier
 * @param itemType category of reward item (SHIELD or PER_EXAM boost)
 * @param itemName display title of the reward item
 * @param itemDescription detailed description of reward item mechanics
 * @param itemConfiguration serialized JSON string of the mechanical configuration
 * @param iconShape icon shape of the offer, or derived for a template (DEC-046)
 * @param iconVariant icon colour variant of the offer, or default for a template
 */
@Builder
public record GoalRewardItemSnapshot(
        Long sourceOfferId,
        String templateId,
        ItemType itemType,
        String itemName,
        String itemDescription,
        String itemConfiguration,
        Integer iconShape,
        String iconVariant
) {

    /**
     * Applies this reward item snapshot into the target goal entity fields.
     *
     * @param goal target goal entity to populate
     */
    public void applyTo(GoalEntity goal) {
        if (goal != null) {
            goal.setSourceOfferId(sourceOfferId);
            goal.setTemplateId(templateId);
            goal.setItemType(itemType);
            goal.setItemName(itemName);
            goal.setItemDescription(itemDescription);
            goal.setItemConfiguration(itemConfiguration);
            goal.setIconShape(iconShape);
            goal.setIconVariant(iconVariant);
        }
    }
}
