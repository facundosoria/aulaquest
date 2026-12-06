package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Unit tests for {@link ItemProvisionDispatcher} (US-5193 T05).
 */
@ExtendWith(MockitoExtension.class)
class ItemProvisionDispatcherTest {

    private static final Long ORDER_ID = 42L;
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String HOLD_ID = "hld-77";
    private static final Long OFFER_ID = 7L;

    @Mock
    private OrderEventPublisher orderEventPublisher;

    private MessagingProperties messagingProperties;

    @BeforeEach
    void setUp() {
        messagingProperties = new MessagingProperties();
    }

    @Test
    @DisplayName("dispatch: publishes ITEM_CONFIRMED to market.events")
    void dispatch_shouldPublishItemConfirmed() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = buildOrder(orderRef);
        CourseCatalogOfferEntity offer = buildShieldOffer();

        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));

        dispatcher.dispatch(order, offer);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), captor.capture());

        EventEnvelope<?> envelope = captor.getValue();
        assertThat(envelope.eventType()).isEqualTo("ITEM_CONFIRMED");
        assertThat(envelope.producer()).isEqualTo("market-service");
        assertThat(envelope.payload()).isInstanceOf(ItemConfirmedPayloadDto.class);

        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) envelope.payload();
        assertThat(payload.studentId()).isEqualTo(STUDENT_ID);
        assertThat(payload.courseId()).isEqualTo(COURSE_ID);
        assertThat(payload.orderId()).isEqualTo(orderRef.toString());
        assertThat(payload.catalogItemId()).isEqualTo(String.valueOf(OFFER_ID));
        assertThat(payload.itemName()).isEqualTo("Escudo");
        assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
        assertThat(payload.effect()).isEqualTo("ABSORB_FAILURE");
        assertThat(payload.aggregateOrderId()).isEqualTo(ORDER_ID);
    }

    @Test
    @DisplayName("dispatch: placeholder templateId takes precedence over numeric offerId")
    void dispatch_shouldUsePlaceholderTemplateId_whenPresent() {
        UUID orderRef = UUID.randomUUID();
        OrderEntity order = buildOrder(orderRef);
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("ITEM-PLACEHOLDER-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo Placeholder")
                .coinPrice(150)
                .build();

        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));

        dispatcher.dispatch(order, offer);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), captor.capture());

        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) captor.getValue().payload();
        assertThat(payload.catalogItemId()).isEqualTo("ITEM-PLACEHOLDER-1");
    }

    // ---- US-7697 T01 (DEC-020): the teacher's mechanics travel in ITEM_CONFIRMED ----

    @Test
    @DisplayName("dispatch: a SHIELD sends maxCharges = charges and its applicable challenge scope, no boost fields")
    void dispatch_shouldSendShieldCharges_andScope() {
        ItemConfirmedPayloadDto payload = dispatchAndCapture(buildShieldOffer());

        assertThat(payload.maxCharges()).isEqualTo(3);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
        assertThat(payload.multiplier()).isNull();
        assertThat(payload.durationMinutes()).isNull();
        assertThat(payload.consumptionRule()).isNull();
    }

    @Test
    @DisplayName("dispatch: a PER_EXAM boost sends maxCharges = attempts, no scope, and its full mechanics")
    void dispatch_shouldSendPerExamBoostAttempts_andMechanics() {
        CourseCatalogOfferEntity offer = boostOffer()
                .boostMode(BoostMode.PER_EXAM)
                .attempts(2)
                .consumptionRule(ConsumptionRule.CONSUME_ON_PASS_ONLY)
                .build();

        ItemConfirmedPayloadDto payload = dispatchAndCapture(offer);

        assertThat(payload.maxCharges()).isEqualTo(2);
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.multiplier()).isEqualByComparingTo("1.50");
        assertThat(payload.durationMinutes()).isNull();
        assertThat(payload.consumptionRule()).isEqualTo(ConsumptionRule.CONSUME_ON_PASS_ONLY);
    }

    @Test
    @DisplayName("dispatch: a TTL boost sends no maxCharges, its multiplier and duration, and a null consumption rule")
    void dispatch_shouldSendTtlBoostMechanics_withoutMaxCharges() {
        CourseCatalogOfferEntity offer = boostOffer()
                .boostMode(BoostMode.TTL)
                .durationMinutes(30)
                .build();

        ItemConfirmedPayloadDto payload = dispatchAndCapture(offer);

        assertThat(payload.maxCharges()).isNull();
        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(payload.multiplier()).isEqualByComparingTo("1.50");
        assertThat(payload.durationMinutes()).isEqualTo(30);
        assertThat(payload.consumptionRule()).isNull();
    }

    @Test
    @DisplayName("dispatch: a boost limited to theoretical challenges and not usable in exams sends both")
    void dispatch_shouldSendBoostScope_andExamEligibility() {
        CourseCatalogOfferEntity offer = boostOffer()
                .boostMode(BoostMode.PER_EXAM)
                .attempts(3)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME)
                .applicableChallenges(ChallengeApplicability.THEORETICAL_ONLY)
                .usableInExams(false)
                .build();

        ItemConfirmedPayloadDto payload = dispatchAndCapture(offer);

        assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.THEORETICAL_ONLY);
        assertThat(payload.usableInExams()).isFalse();
        assertThat(payload.maxCharges()).isEqualTo(3);
    }

    @Test
    @DisplayName("dispatch: a BOOST_COINS sends the boost mechanics like a BOOST_XP")
    void dispatch_shouldSendBoostMechanics_forBoostCoins() {
        CourseCatalogOfferEntity offer = boostOffer()
                .itemType(ItemType.BOOST_COINS)
                .boostMode(BoostMode.PER_EXAM)
                .attempts(1)
                .build();

        ItemConfirmedPayloadDto payload = dispatchAndCapture(offer);

        assertThat(payload.maxCharges()).isEqualTo(1);
        assertThat(payload.multiplier()).isEqualByComparingTo("1.50");
    }

    @Test
    @DisplayName("dispatch: a LIFE has no ITEM_CONFIRMED mechanics, so it fails fast naming the type")
    void dispatch_shouldFailFast_whenItemIsNeitherShieldNorBoost() {
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-life")
                .itemType(ItemType.LIFE)
                .customName("Vida")
                .coinPrice(100)
                .livesGranted(1)
                .build();
        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));
        OrderEntity order = buildOrder(UUID.randomUUID());

        assertThatThrownBy(() -> dispatcher.dispatch(order, offer))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("LIFE");
        verify(orderEventPublisher, never()).publishForOrder(any(), any(), any());
    }

    // ---- US-13382 T04 (DEC-046 §6): the order's icon copy, behind the property ----

    @Test
    @DisplayName("dispatch: with the icon property off, the payload has no icon although the order has one")
    void dispatch_shouldSendNoIcon_whenPropertyOff() {
        ItemConfirmedPayloadDto payload = dispatchAndCapture(iconOrder(), iconOffer(), false);

        assertThat(payload.iconShape()).isNull();
        assertThat(payload.iconVariant()).isNull();
    }

    @Test
    @DisplayName("dispatch: with the icon property on, the payload sends the order's copy, not the offer's icon")
    void dispatch_shouldSendTheOrderIcon_whenPropertyOn() {
        ItemConfirmedPayloadDto payload = dispatchAndCapture(iconOrder(), iconOffer(), true);

        assertThat(payload.iconShape()).isEqualTo(3);
        assertThat(payload.iconVariant()).isEqualTo("amber");
    }

    private OrderEntity iconOrder() {
        OrderEntity order = buildOrder(UUID.randomUUID());
        order.setIconShape(3);
        order.setIconVariant("amber");
        return order;
    }

    private CourseCatalogOfferEntity iconOffer() {
        CourseCatalogOfferEntity offer = buildShieldOffer();
        offer.setIconShape(1);
        offer.setIconVariant("azure");
        return offer;
    }

    private ItemConfirmedPayloadDto dispatchAndCapture(OrderEntity order, CourseCatalogOfferEntity offer,
            boolean iconEnabled) {
        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(iconEnabled));

        dispatcher.dispatch(order, offer);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(TestOrganizations.ORG_A),
                captor.capture());
        return (ItemConfirmedPayloadDto) captor.getValue().payload();
    }

    private ItemConfirmedPayloadDto dispatchAndCapture(CourseCatalogOfferEntity offer) {
        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));

        dispatcher.dispatch(buildOrder(UUID.randomUUID()), offer);

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), any(), captor.capture());
        return (ItemConfirmedPayloadDto) captor.getValue().payload();
    }

    private CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder boostOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-boost")
                .itemType(ItemType.BOOST_XP)
                .customName("Boost XP")
                .coinPrice(200)
                .multiplier(new BigDecimal("1.50"))
                .active(true)
                .deleted(false);
    }

    private OrderEntity buildOrder(UUID orderRef) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(ORDER_ID)
                .orderRef(orderRef)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(OFFER_ID)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.HOLD_GRANTED)
                .holdId(HOLD_ID)
                .build();
    }

    private CourseCatalogOfferEntity buildShieldOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID)
                .courseId(COURSE_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(350)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .active(true)
                .deleted(false)
                .build();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("sameMechanicsOffers")
    @DisplayName("dispatchChestPrize: a prize copied from an offer sends the same mechanics as the offer (US-12004 T04)")
    void dispatchChestPrize_shouldSendTheSameMechanics_asTheOffer(CourseCatalogOfferEntity offer) {
        ItemConfirmedPayloadDto direct = dispatchAndCapture(offer);
        org.mockito.Mockito.clearInvocations(orderEventPublisher);
        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(false));
        ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot copy =
                ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot.fromOffer(offer);

        dispatcher.dispatchChestPrize(buildOrder(UUID.randomUUID()), ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity
                .builder().orderId(ORDER_ID).itemSnapshot(copy).build());

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(TestOrganizations.ORG_A),
                captor.capture());
        ItemConfirmedPayloadDto chest = (ItemConfirmedPayloadDto) captor.getValue().payload();
        assertThat(chest).usingRecursiveComparison()
                .comparingOnlyFields("itemType", "effect", "maxCharges", "applicableChallengeScope", "usableInExams",
                        "multiplier", "durationMinutes", "consumptionRule", "aggregateOrderId", "itemName")
                .isEqualTo(direct);
        assertThat(chest.catalogItemId()).isEqualTo(offer.getTemplateId());
    }

    @Test
    @DisplayName("dispatchChestPrize: the icon that travels is the drawn prize's, never one of the chest")
    void dispatchChestPrize_shouldSendThePrizeIcon_whenPropertyOn() {
        ItemProvisionDispatcher dispatcher = new ItemProvisionDispatcher(
                orderEventPublisher, messagingProperties, new ItemConfirmedIconPolicy(true));
        ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot copy =
                ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot.fromOffer(CourseCatalogOfferEntity.builder()
                        .organizationId(TestOrganizations.ORG_A).id(OFFER_ID).templateId("tmpl-1")
                        .itemType(ItemType.SHIELD).customName("Escudo").charges(3).iconShape(2).iconVariant("azure")
                        .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY).build());

        dispatcher.dispatchChestPrize(buildOrder(UUID.randomUUID()), ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity
                .builder().orderId(ORDER_ID).itemSnapshot(copy).build());

        ArgumentCaptor<EventEnvelope<?>> captor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(orderEventPublisher).publishForOrder(eq("market.events"), eq(TestOrganizations.ORG_A),
                captor.capture());
        ItemConfirmedPayloadDto payload = (ItemConfirmedPayloadDto) captor.getValue().payload();
        assertThat(payload.iconShape()).isEqualTo(2);
        assertThat(payload.iconVariant()).isEqualTo("azure");
    }

    static java.util.stream.Stream<CourseCatalogOfferEntity> sameMechanicsOffers() {
        CourseCatalogOfferEntity shield = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(OFFER_ID)
                .templateId("tmpl-1")
                .itemType(ItemType.SHIELD).customName("Escudo").charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY).build();
        CourseCatalogOfferEntity perExam = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(OFFER_ID)
                .templateId("tmpl-2")
                .itemType(ItemType.BOOST_XP).customName("Boost XP").boostMode(BoostMode.PER_EXAM).attempts(2)
                .multiplier(new BigDecimal("1.50")).consumptionRule(ConsumptionRule.ALWAYS_CONSUME).build();
        CourseCatalogOfferEntity coins = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A).id(OFFER_ID)
                .templateId("tmpl-3")
                .itemType(ItemType.BOOST_COINS).customName("Boost monedas").boostMode(BoostMode.TTL).durationMinutes(60)
                .multiplier(new BigDecimal("2.00")).build();
        CourseCatalogOfferEntity scoped = CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(OFFER_ID).templateId("tmpl-4").itemType(ItemType.BOOST_XP).customName("Boost práctico")
                .boostMode(BoostMode.TTL).durationMinutes(45).multiplier(new BigDecimal("1.25"))
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY).usableInExams(false).build();
        return java.util.stream.Stream.of(shield, perExam, coins, scoped);
    }
}
