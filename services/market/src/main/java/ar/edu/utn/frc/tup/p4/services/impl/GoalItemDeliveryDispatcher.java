package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.BoostEligibility;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

/**
 * Delivers a funded goal's item (US-9474 T03; DEC-029 D17, D29, D30): one
 * {@code ITEM_CONFIRMED} on {@code market.events} per charged contribution,
 * written through the outbox in the caller's transaction, after the
 * collective charge was confirmed.
 *
 * <p>The payload is the direct purchase's ({@link ItemProvisionDispatcher})
 * with {@code order_id = catalog_item_id = goal_ref} (Q-026 #6) and the
 * mechanics of the goal's {@code item_configuration}. Each row is a
 * {@code GOAL_CONTRIBUTION} keyed by the contributor's {@code student_id}.</p>
 */
@Component
@RequiredArgsConstructor
public class GoalItemDeliveryDispatcher {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(GoalItemDeliveryDispatcher.class);

    /**
     * Order event publisher port (outbox-backed).
     */
    private final OrderEventPublisher orderEventPublisher;

    /**
     * Messaging configuration holding topics and default producer.
     */
    private final MessagingProperties messagingProperties;

    /**
     * Reads the goal's stored {@code item_configuration}.
     */
    private final ObjectMapper objectMapper;

    /**
     * Adds the goal's icon copy while its property is on (US-13382 T04).
     */
    private final ItemConfirmedIconPolicy iconPolicy;

    /**
     * Writes one {@code ITEM_CONFIRMED} per charged contribution and moves
     * each one to {@code ITEM_REQUESTED}. An item Accounting would not accept
     * (not a shield or a {@code PER_EXAM} boost, or {@code max_charges} not
     * positive) is logged at {@code ERROR} and nothing is sent: the coins
     * are already charged, so throwing would only leave the goal settling.
     * Goal creation already rules that out (D28).
     *
     * @param goal the {@code FUNDED} goal with {@code benefit_type = ITEM}
     * @param charged its {@code CHARGED} contributions, with the item {@code PENDING}
     * @param now the time stored as {@code item_requested_at}
     * @throws NullPointerException when any argument is null
     */
    public void dispatch(GoalEntity goal, List<GoalContributionEntity> charged, LocalDateTime now) {
        Objects.requireNonNull(goal, "goal must not be null");
        Objects.requireNonNull(charged, "charged must not be null");
        Objects.requireNonNull(now, "now must not be null");
        OfferConfigurationRequestDto configuration = readConfiguration(goal);
        Integer maxCharges = configuration == null ? null : maxChargesOf(goal.getItemType(), configuration);
        if (maxCharges == null || maxCharges <= 0 || goal.getItemName() == null || goal.getItemName().isBlank()) {
            LOGGER.error("Goal item not deliverable, no ITEM_CONFIRMED sent: goalId={}, itemType={}, maxCharges={}",
                    goal.getId(), goal.getItemType(), maxCharges);
            return;
        }
        String topic = messagingProperties.getTopics().getMarketEvents();
        for (GoalContributionEntity contribution : charged) {
            EventEnvelope<ItemConfirmedPayloadDto> envelope = EventEnvelope.of(
                    ItemProvisionDispatcher.ITEM_CONFIRMED_EVENT_TYPE, messagingProperties.getProducer(),
                    iconPolicy.withIcon(payloadOf(goal, configuration, contribution.getStudentId()),
                            goal.getIconShape(), goal.getIconVariant()));
            orderEventPublisher.publish(topic, SagaRouting.goalItem(contribution.getId(), contribution.getStudentId(),
                            goal.getOrganizationId()),
                    envelope);
            contribution.markItemRequested(now);
        }
        LOGGER.info("Goal items requested: goalId={}, contributors={}", goal.getId(), charged.size());
    }

    /**
     * Builds one contributor's payload. A shield sends its charges and
     * scope; a {@code PER_EXAM} boost sends its attempts as
     * {@code max_charges}, its multiplier, duration, consumption rule,
     * scope and exam eligibility (ALL and usable when not stored).
     * The builder is a local {@code var} so no signature names the
     * Lombok-generated type.
     *
     * @param goal the funded goal
     * @param configuration the goal's item mechanics
     * @param studentId the contributor
     * @return the {@code ITEM_CONFIRMED} payload
     */
    private static ItemConfirmedPayloadDto payloadOf(GoalEntity goal, OfferConfigurationRequestDto configuration,
            String studentId) {
        ItemType itemType = goal.getItemType();
        String goalRef = goal.bankOrderId();
        var builder = ItemConfirmedPayloadDto.builder()
                .studentId(studentId)
                .courseId(goal.getCourseId())
                .orderId(goalRef)
                .catalogItemId(goalRef)
                .itemName(goal.getItemName())
                .itemType(itemType)
                .effect(ItemConfirmedPayloadDto.effectCodeFor(itemType))
                .maxCharges(maxChargesOf(itemType, configuration));
        if (itemType == ItemType.SHIELD) {
            builder.applicableChallengeScope(configuration.getApplicableChallenges())
                    .usableInExams(Boolean.TRUE.equals(configuration.getUsableInExams()));
        } else {
            builder.applicableChallengeScope(BoostEligibility.scopeOrDefault(configuration.getApplicableChallenges()))
                    .usableInExams(BoostEligibility.usableInExamsOrDefault(configuration.getUsableInExams()))
                    .multiplier(configuration.getMultiplier())
                    .durationMinutes(configuration.getDurationMinutes())
                    .consumptionRule(configuration.getConsumptionRule());
        }
        return builder.build();
    }

    /**
     * Resolves {@code max_charges}: a shield's charges or a {@code PER_EXAM}
     * boost's attempts. Any other item has none.
     *
     * @param itemType the goal's item type
     * @param configuration the goal's item mechanics
     * @return the uses of the item, or {@code null} when it has none
     */
    private static Integer maxChargesOf(ItemType itemType, OfferConfigurationRequestDto configuration) {
        if (itemType == ItemType.SHIELD) {
            return configuration.getCharges();
        }
        boolean boost = itemType == ItemType.BOOST_XP || itemType == ItemType.BOOST_COINS;
        return boost && configuration.getBoostMode() == BoostMode.PER_EXAM ? configuration.getAttempts() : null;
    }

    /**
     * Reads the goal's stored mechanics, like {@code GoalMapper}.
     *
     * @param goal the goal
     * @return the mechanics, or {@code null} when missing or unreadable
     */
    private OfferConfigurationRequestDto readConfiguration(GoalEntity goal) {
        String json = goal.getItemConfiguration();
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, OfferConfigurationRequestDto.class);
        } catch (JsonProcessingException ex) {
            LOGGER.warn("Failed to parse stored item_configuration for goal id {}: {}", goal.getId(), ex.getMessage());
            return null;
        }
    }
}
