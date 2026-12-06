package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCancelReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalCoinsOutcome;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import lombok.Builder;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Domain payload for collective goal notifications published to
 * {@code market.events} (US-9479 T02 / Task-9560).
 *
 * @param goalId unique reference of the collective goal
 * @param courseId course cohort identifier
 * @param title goal display title
 * @param benefitType benefit type awarded upon fulfillment (ITEM or EXTERNAL)
 * @param benefitTitle benefit item name or external title
 * @param targetAmount coin amount required to fulfill the goal
 * @param confirmedAmount coin amount confirmed at the moment of the event
 * @param closesAt goal closing deadline in UTC
 * @param professorId identifier of the professor who created the goal
 * @param recipientUserIds resolved recipient user identifiers in stable order
 * @param coinsOutcome coin resolution outcome for FAILED and CANCELLED
 * @param cancelReason cancellation cause, only present for CANCELLED
 */
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({
        "goal_id",
        "course_id",
        "title",
        "benefit_type",
        "benefit_title",
        "target_amount",
        "confirmed_amount",
        "closes_at",
        "professor_id",
        "recipient_user_ids",
        "coins_outcome",
        "cancel_reason"
})
public record GoalNotificationPayloadDto(
        @JsonProperty("goal_id")
        UUID goalId,

        @JsonProperty("course_id")
        String courseId,

        @JsonProperty("title")
        String title,

        @JsonProperty("benefit_type")
        GoalBenefitType benefitType,

        @JsonProperty("benefit_title")
        String benefitTitle,

        @JsonProperty("target_amount")
        Long targetAmount,

        @JsonProperty("confirmed_amount")
        Long confirmedAmount,

        @JsonProperty("closes_at")
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant closesAt,

        @JsonProperty("professor_id")
        String professorId,

        @JsonProperty("recipient_user_ids")
        List<String> recipientUserIds,

        @JsonProperty("coins_outcome")
        GoalCoinsOutcome coinsOutcome,

        @JsonProperty("cancel_reason")
        GoalCancelReason cancelReason
) {
    /**
     * Compact constructor guaranteeing that {@code recipientUserIds} is never null.
     */
    @SuppressWarnings("PMD.UnusedAssignment")
    public GoalNotificationPayloadDto {
        recipientUserIds = recipientUserIds != null ? List.copyOf(recipientUserIds) : List.of();
    }
}
