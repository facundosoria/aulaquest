package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * {@code ITEM_CONFIRMED} payload: identity, mechanics (DEC-020; an explicit
 * {@code null} when not applicable) and icon (DEC-046; absent when null).
 *
 * @param studentId student identifier
 * @param courseId course cohort identifier
 * @param orderId order UUID, echoed as {@code ITEM_CREDITED}'s reference
 * @param catalogItemId catalog offer identifier
 * @param itemName catalog item display name
 * @param itemType catalog item type
 * @param effect wire code of the item's effect
 * @param maxCharges uses of the item, {@code null} for a TTL boost
 * @param applicableChallengeScope challenges the item applies to, required
 * @param usableInExams whether a shield can be used in exams; required by the
 *        wire contract
 * @param multiplier boost multiplier, {@code null} for a shield
 * @param durationMinutes TTL boost duration in minutes
 * @param consumptionRule boost consumption rule, if configured
 * @param iconShape copied icon shape, only with the icon property on
 * @param iconVariant copied icon colour variant, with {@code iconShape}
 * @param aggregateOrderId internal order id for the outbox, not serialized
 */
@Builder(toBuilder = true)
@JsonPropertyOrder({"student_id", "course_id", "order_id", "catalog_item_id", "item_name", "item_type", "effect",
        "max_charges", "applicable_challenge_scope", "usable_in_exams", "multiplier", "duration_minutes", "consumption_rule",
        "icon_shape", "icon_variant"})
public record ItemConfirmedPayloadDto(
        @JsonProperty("student_id")
        String studentId,
        @JsonProperty("course_id")
        String courseId,
        @JsonProperty("order_id")
        String orderId,
        @JsonProperty("catalog_item_id")
        String catalogItemId,
        @JsonProperty("item_name")
        String itemName,
        @JsonProperty("item_type")
        ItemType itemType,
        @JsonProperty("effect")
        String effect,
        @JsonProperty("max_charges")
        Integer maxCharges,
        @JsonProperty("applicable_challenge_scope")
        ChallengeApplicability applicableChallengeScope,
        @JsonProperty("usable_in_exams")
        boolean usableInExams,
        @JsonProperty("multiplier")
        BigDecimal multiplier,
        @JsonProperty("duration_minutes")
        Integer durationMinutes,
        @JsonProperty("consumption_rule")
        ConsumptionRule consumptionRule,
        @JsonProperty("icon_shape")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Integer iconShape,
        @JsonProperty("icon_variant")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String iconVariant,
        @JsonIgnore Long aggregateOrderId
) implements OrderScopedPayload {

    /**
     * Compact constructor validating the identity fields according
     * to Accounting's contract. The mechanics are validated by the offer
     * configuration rules when the teacher publishes the offer.
     */
    public ItemConfirmedPayloadDto {
        ExternalId.require("studentId", studentId);
        ExternalId.require("courseId", courseId);
        ExternalId.requireOrderId(orderId);
        Objects.requireNonNull(catalogItemId, "catalogItemId must not be null");
        if (catalogItemId.isBlank()) {
            throw new IllegalArgumentException("catalogItemId must not be blank");
        }
        Objects.requireNonNull(itemName, "itemName must not be null");
        if (itemName.isBlank()) {
            throw new IllegalArgumentException("itemName must not be blank");
        }
        Objects.requireNonNull(itemType, "itemType must not be null");
        Objects.requireNonNull(effect, "effect must not be null");
        if (effect.isBlank()) {
            throw new IllegalArgumentException("effect must not be blank");
        }
    }

    /**
     * Maps an {@link ItemType} to the canonical wire effect code
     * expected by Accounting.
     *
     * @param itemType the purchased offer's item type
     * @return the wire effect code, or {@code null} if itemType is null
     */
    public static String effectCodeFor(ItemType itemType) {
        if (itemType == null) {
            return null;
        }
        return switch (itemType) {
            case SHIELD -> "ABSORB_FAILURE";
            case BOOST_XP -> "BOOST_XP";
            case BOOST_COINS -> "BOOST_COINS";
            case LIFE -> "EXTRA_LIFE";
            case AI_CREDITS -> null;
            case ROBOT_SKIN -> null;
        };
    }
}
