package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for {@link GoalItemDeliveryDispatcher} (US-9474 T03; DEC-029
 * D17, D28, D29, D30; Q-026 #6): one {@code ITEM_CONFIRMED} per charged
 * contribution with {@code order_id = catalog_item_id = goal_ref}, keyed by
 * the contributor, and nothing for an item Accounting would not accept.
 */
@ExtendWith(MockitoExtension.class)
class GoalItemDeliveryDispatcherTest {

    private static final Long GOAL_ID = 31L;
    private static final UUID GOAL_REF = UUID.fromString("5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f");
    private static final String COURSE_ID = "COURSE_GOAL_9474";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 11, 10, 10, 0);

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private OrderEventPublisher orderEventPublisher;

    private GoalItemDeliveryDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new GoalItemDeliveryDispatcher(orderEventPublisher, new MessagingProperties(), objectMapper,
                new ItemConfirmedIconPolicy(false));
    }

    private ItemConfirmedPayloadDto dispatchIconGoal(boolean iconEnabled) throws JsonProcessingException {
        GoalItemDeliveryDispatcher iconDispatcher = new GoalItemDeliveryDispatcher(orderEventPublisher,
                new MessagingProperties(), objectMapper, new ItemConfirmedIconPolicy(iconEnabled));
        GoalEntity goal = goal(ItemType.SHIELD, shield(2));
        goal.setIconShape(4);
        goal.setIconVariant("emerald");

        iconDispatcher.dispatch(goal, List.of(charged(1L)), NOW);

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        return (ItemConfirmedPayloadDto) envelope.getValue().payload();
    }

    @Test
    @DisplayName("US-13382 T04: with the icon property off, no icon is sent although the goal has one")
    void iconOff_shouldSendNoIcon() throws JsonProcessingException {
        ItemConfirmedPayloadDto payload = dispatchIconGoal(false);

        assertThat(payload.iconShape()).isNull();
        assertThat(payload.iconVariant()).isNull();
    }

    @Test
    @DisplayName("US-13382 T04: with the icon property on, each contributor gets the goal's icon copy")
    void iconOn_shouldSendTheGoalIcon() throws JsonProcessingException {
        ItemConfirmedPayloadDto payload = dispatchIconGoal(true);

        assertThat(payload.iconShape()).isEqualTo(4);
        assertThat(payload.iconVariant()).isEqualTo("emerald");
    }

    private GoalEntity goal(ItemType itemType, OfferConfigurationRequestDto configuration)
            throws JsonProcessingException {
        return GoalEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(GOAL_ID)
                .goalRef(GOAL_REF)
                .courseId(COURSE_ID)
                .benefitType(GoalBenefitType.ITEM)
                .itemType(itemType)
                .itemName("Escudo del curso")
                .itemConfiguration(configuration == null ? null : objectMapper.writeValueAsString(configuration))
                .status(GoalStatus.FUNDED)
                .build();
    }

    private static GoalContributionEntity charged(long id) {
        return GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .goalId(GOAL_ID)
                .studentId("student-" + id)
                .status(GoalContributionStatus.CHARGED)
                .itemStatus(GoalItemDeliveryStatus.PENDING)
                .build();
    }

    private static OfferConfigurationRequestDto shield(int charges) {
        return OfferConfigurationRequestDto.builder()
                .charges(charges)
                .applicableChallenges(ChallengeApplicability.ALL)
                .build();
    }

    @Test
    @DisplayName("A shield goal writes one ITEM_CONFIRMED per contributor, keyed by its student, with "
            + "order_id = catalog_item_id = goal_ref, and requests each item")
    void shield_shouldWriteOneItemConfirmedPerContributor() throws JsonProcessingException {
        GoalContributionEntity first = charged(1L);
        GoalContributionEntity second = charged(2L);

        dispatcher.dispatch(goal(ItemType.SHIELD, shield(2)), List.of(first, second), NOW);

        ArgumentCaptor<SagaRouting> routing = ArgumentCaptor.forClass(SagaRouting.class);
        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher, times(2)).publish(eq("market.events"), routing.capture(), envelope.capture());
        assertThat(routing.getAllValues()).containsExactly(
                SagaRouting.goalItem(1L, "student-1", TestOrganizations.ORG_A), SagaRouting.goalItem(2L, "student-2", TestOrganizations.ORG_A));
        assertThat(envelope.getValue().eventType()).isEqualTo("ITEM_CONFIRMED");
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.studentId()).isEqualTo("student-2");
        assertThat(payload.courseId()).isEqualTo(COURSE_ID);
        assertThat(payload.orderId()).isEqualTo(GOAL_REF.toString());
        assertThat(payload.catalogItemId()).isEqualTo(GOAL_REF.toString());
        assertThat(payload.itemName()).isEqualTo("Escudo del curso");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.effect()).isEqualTo("ABSORB_FAILURE");
        assertThat(payload.maxCharges()).isEqualTo(2);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.multiplier()).isNull();
        assertThat(payload.aggregateOrderId()).isNull();
        assertThat(first.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.ITEM_REQUESTED);
        assertThat(second.getItemRequestedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("A PER_EXAM boost sends its attempts as max_charges, its multiplier and its consumption rule")
    void perExamBoost_shouldSendItsMechanics() throws JsonProcessingException {
        OfferConfigurationRequestDto boost = OfferConfigurationRequestDto.builder()
                .boostMode(BoostMode.PER_EXAM)
                .attempts(3)
                .multiplier(new BigDecimal("1.5"))
                .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                .build();

        dispatcher.dispatch(goal(ItemType.BOOST_XP, boost), List.of(charged(1L)), NOW);

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.effect()).isEqualTo("BOOST_XP");
        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.multiplier()).isEqualByComparingTo("1.5");
        assertThat(payload.consumptionRule()).isEqualTo(ConsumptionRule.CONSUME_ON_PASS_ONLY);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.usableInExams()).isTrue();
    }

    @Test
    @DisplayName("A boost goal sends the scope and exam eligibility stored in its configuration")
    void boost_shouldSendItsScopeAndExamEligibility() throws JsonProcessingException {
        OfferConfigurationRequestDto boost = OfferConfigurationRequestDto.builder()
                .boostMode(BoostMode.PER_EXAM)
                .attempts(2)
                .multiplier(new BigDecimal("2.0"))
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .usableInExams(false)
                .build();

        dispatcher.dispatch(goal(ItemType.BOOST_COINS, boost), List.of(charged(1L)), NOW);

        ArgumentCaptor<EventEnvelope<?>> envelope = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publish(eq("market.events"), any(SagaRouting.class), envelope.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.getValue().payload();
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(payload.usableInExams()).isFalse();
    }

    @Test
    @DisplayName("An item Accounting would reject (TTL boost, no positive max_charges, no configuration) sends "
            + "nothing and leaves the items PENDING, without an error")
    void undeliverableItem_shouldSendNothing() throws JsonProcessingException {
        OfferConfigurationRequestDto ttlBoost = OfferConfigurationRequestDto.builder()
                .boostMode(BoostMode.TTL)
                .durationMinutes(60)
                .multiplier(new BigDecimal("2"))
                .build();
        GoalContributionEntity contribution = charged(1L);

        dispatcher.dispatch(goal(ItemType.BOOST_COINS, ttlBoost), List.of(contribution), NOW);
        dispatcher.dispatch(goal(ItemType.SHIELD, shield(0)), List.of(contribution), NOW);
        dispatcher.dispatch(goal(ItemType.SHIELD, null), List.of(contribution), NOW);
        dispatcher.dispatch(goal(ItemType.LIFE, shield(2)), List.of(contribution), NOW);

        verifyNoInteractions(orderEventPublisher);
        assertThat(contribution.getItemStatus()).isEqualTo(GoalItemDeliveryStatus.PENDING);
    }

    @Test
    @DisplayName("An unreadable item_configuration sends nothing")
    void unreadableConfiguration_shouldSendNothing() throws JsonProcessingException {
        GoalEntity goal = goal(ItemType.SHIELD, null);
        goal.setItemConfiguration("{not json");

        dispatcher.dispatch(goal, List.of(charged(1L)), NOW);

        verifyNoInteractions(orderEventPublisher);
    }
}
