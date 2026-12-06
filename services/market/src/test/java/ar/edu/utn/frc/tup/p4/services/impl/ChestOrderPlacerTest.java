package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestLimitReachedException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ConcurrentPurchaseKeyException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidRequestException;
import ar.edu.utn.frc.tup.p4.exceptions.TtlBoostUnavailableException;
import ar.edu.utn.frc.tup.p4.models.chests.ChestDrawResult;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.ChestOrderDrawRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChestRewardRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Creating a chest order inside the purchase transaction (US-12004 T04 / Task #12019).
 */
@ExtendWith(MockitoExtension.class)
class ChestOrderPlacerTest {

    private static final String COURSE = "8a1f3c52-6d4e-4b7a-9c0d-2e5f7a9b1c3d";
    private static final String STUDENT = "3b9e7d21-0c6a-4f58-8e2b-5d1a9c7f4e60";
    private static final Long CHEST_ID = 7L;
    private static final String KEY = "key-1";
    private static final String FINGERPRINT = "f".repeat(64);

    @Mock
    private ChestRepository chestRepository;

    @Mock
    private ChestRewardRepository rewardRepository;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private ChestOrderDrawRepository drawRepository;

    @Mock
    private ChestPurchaseLimitGuard limitGuard;

    @Mock
    private ChestDrawer drawer;

    private ChestOrderPlacer placer;

    private ChestEntity chest;

    @BeforeEach
    void setUp() {
        placer = new ChestOrderPlacer(chestRepository, rewardRepository, orderRepository, drawRepository, limitGuard,
                drawer, new TtlBoostPolicy(false), new ChestCoinPrizePolicy(true), new ChestXpPrizePolicy(true));
        chest = ChestEntity.builder().id(CHEST_ID).organizationId(ORG_A).courseId(COURSE).createdBy("professor").name("Cofre de la semana")
                .coinPrice(150).status(ChestStatus.PUBLISHED).build();
        lenient().when(orderRepository.save(any(OrderEntity.class))).thenAnswer(invocation -> {
            OrderEntity order = invocation.getArgument(0);
            order.setId(55L);
            return order;
        });
    }

    private static ChestRewardEntity prize(long id, ItemType type, BoostMode mode, Integer lives) {
        return ChestRewardEntity.builder().id(id).chestId(CHEST_ID).rarity(ChestRarity.EPIC).position((int) id)
                .itemValue(40).itemSnapshot(AuctionItemSnapshot.builder().templateId("TPL-" + id)
                        .itemName("Premio " + id).itemType(type).boostMode(mode).charges(3).livesGranted(lives)
                        .iconShape(4).iconVariant("amber").build())
                .build();
    }

    private void givenPrizes(List<ChestRewardEntity> prizes) {
        when(chestRepository.findForUpdate(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.of(chest));
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT)).thenReturn(Optional.empty());
        when(rewardRepository
                .findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG_A, CHEST_ID)).thenReturn(prizes);
    }

    private OrderEntity place() {
        return placer.place(ORG_A, COURSE, STUDENT, CHEST_ID, KEY, FINGERPRINT);
    }

    private void assertNothingSaved() {
        verify(orderRepository, never()).save(any());
        verify(drawRepository, never()).save(any());
    }

    @Test
    @DisplayName("Saves the chest order and its draw, in that order, after the lock, the limit and the draw")
    void place_should_saveTheOrderAndTheDraw() {
        ChestRewardEntity shield = prize(31L, ItemType.SHIELD, null, null);
        givenPrizes(List.of(shield));
        when(drawer.draw(chest, List.of(shield))).thenReturn(new ChestDrawResult(shield, ChestRarity.EPIC));

        OrderEntity saved = place();

        InOrder order = inOrder(chestRepository, orderRepository, limitGuard, drawer, drawRepository);
        order.verify(chestRepository).findForUpdate(ORG_A, CHEST_ID, COURSE);
        order.verify(orderRepository).findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT);
        order.verify(limitGuard).check(chest, STUDENT);
        order.verify(drawer).draw(chest, List.of(shield));
        order.verify(orderRepository).save(any(OrderEntity.class));
        ArgumentCaptor<ChestOrderDrawEntity> draw = ArgumentCaptor.forClass(ChestOrderDrawEntity.class);
        order.verify(drawRepository).save(draw.capture());

        assertThat(saved.getOrganizationId()).isEqualTo(ORG_A);
        assertThat(saved.getOrderKind()).isEqualTo(OrderKind.CHEST);
        assertThat(saved.getChestId()).isEqualTo(CHEST_ID);
        assertThat(saved.getOfferId()).isNull();
        assertThat(saved.getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(saved.getOfferName()).isEqualTo("Cofre de la semana");
        assertThat(saved.getQuantity()).isEqualTo(1);
        assertThat(saved.getAppliedPrice()).isEqualByComparingTo(new BigDecimal("150"));
        assertThat(saved.getStatus()).isEqualTo(OrderStatus.CREATED);
        assertThat(saved.getIconShape()).isNull();
        assertThat(saved.getIconVariant()).isNull();
        assertThat(saved.getStockReservationId()).isNull();
        assertThat(saved.getCourseId()).isEqualTo(COURSE);
        assertThat(saved.getStudentId()).isEqualTo(STUDENT);
        assertThat(saved.getIdempotencyKey()).isEqualTo(KEY);
        assertThat(saved.getRequestFingerprint()).isEqualTo(FINGERPRINT);
        assertThat(saved.getOrderRef()).isNotNull();
        assertThat(saved.getDeleted()).isFalse();

        assertThat(draw.getValue().getOrderId()).isEqualTo(55L);
        assertThat(draw.getValue().getRewardId()).isEqualTo(31L);
        assertThat(draw.getValue().getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(draw.getValue().getItemSnapshot().getIconShape()).isEqualTo(4);
    }

    @Test
    @DisplayName("A life prize stores its lives as the quantity")
    void place_should_storeTheLivesOfALifePrize() {
        ChestRewardEntity life = prize(32L, ItemType.LIFE, null, 2);
        givenPrizes(List.of(life));
        when(drawer.draw(chest, List.of(life))).thenReturn(new ChestDrawResult(life, ChestRarity.EPIC));

        OrderEntity saved = place();

        assertThat(saved.getItemType()).isEqualTo(ItemType.LIFE);
        assertThat(saved.getQuantity()).isEqualTo(2);
    }

    @Test
    @DisplayName("DEC-034: a coins prize leaves the order without item type, with quantity 1, and stores its amount")
    void place_should_storeACoinsOrder_withoutItemType() {
        ChestRewardEntity coins = ChestRewardEntity.builder().id(33L).chestId(CHEST_ID).rarity(ChestRarity.RARE)
                .position(0).rewardKind(ChestRewardKind.COINS).coinAmount(150).itemValue(150).build();
        givenPrizes(List.of(coins));
        when(drawer.draw(chest, List.of(coins))).thenReturn(new ChestDrawResult(coins, ChestRarity.RARE));

        OrderEntity saved = place();

        assertThat(saved.getItemType()).isNull();
        assertThat(saved.getQuantity()).isEqualTo(1);
        assertThat(saved.isChestPostChargePrize()).isTrue();
        ArgumentCaptor<ChestOrderDrawEntity> draw = ArgumentCaptor.forClass(ChestOrderDrawEntity.class);
        verify(drawRepository).save(draw.capture());
        assertThat(draw.getValue().getRewardKind()).isEqualTo(ChestRewardKind.COINS);
        assertThat(draw.getValue().getCoinAmount()).isEqualTo(150);
    }

    @Test
    @DisplayName("DEC-033: an XP prize leaves the order without item type, with quantity 1, and stores its amount")
    void place_should_storeAnXpOrder_withoutItemType() {
        ChestRewardEntity xp = ChestRewardEntity.builder().id(34L).chestId(CHEST_ID).rarity(ChestRarity.EPIC)
                .position(0).rewardKind(ChestRewardKind.XP).xpAmount(300).build();
        givenPrizes(List.of(xp));
        when(drawer.draw(chest, List.of(xp))).thenReturn(new ChestDrawResult(xp, ChestRarity.EPIC));

        OrderEntity saved = place();

        assertThat(saved.getItemType()).isNull();
        assertThat(saved.getQuantity()).isEqualTo(1);
        assertThat(saved.isChestPostChargePrize()).isTrue();
        ArgumentCaptor<ChestOrderDrawEntity> draw = ArgumentCaptor.forClass(ChestOrderDrawEntity.class);
        verify(drawRepository).save(draw.capture());
        assertThat(draw.getValue().getRewardKind()).isEqualTo(ChestRewardKind.XP);
        assertThat(draw.getValue().getXpAmount()).isEqualTo(300);
        assertThat(draw.getValue().getRewardName()).isEqualTo("300 XP");
    }

    private static ChestRewardEntity xpPrize() {
        return ChestRewardEntity.builder().id(34L).chestId(CHEST_ID).rarity(ChestRarity.EPIC)
                .position(0).rewardKind(ChestRewardKind.XP).xpAmount(300).build();
    }

    private void givenPrizes(String course, String student, List<ChestRewardEntity> prizes) {
        ChestEntity other = ChestEntity.builder().id(CHEST_ID).organizationId(ORG_A).courseId(course)
                .createdBy("professor").name("Cofre").coinPrice(150).status(ChestStatus.PUBLISHED).build();
        when(chestRepository.findForUpdate(ORG_A, CHEST_ID, course)).thenReturn(Optional.of(other));
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, student))
                .thenReturn(Optional.empty());
        when(rewardRepository
                .findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG_A, CHEST_ID)).thenReturn(prizes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"student-1", "3b9e7d21-0c6a-4f58-8e2b-5d1a9c7f4e6", "3b9e7d21x0c6a-4f58-8e2b-5d1a9c7f4e60"})
    @DisplayName("DEC-033: a chest with an XP prize and a student that is not a UUID is a 400 before the draw")
    void place_should_rejectAnXpChest_whenTheStudentIsNotAUuid(String student) {
        givenPrizes(COURSE, student, List.of(prize(31L, ItemType.SHIELD, null, null), xpPrize()));

        assertThatThrownBy(() -> placer.place(ORG_A, COURSE, student, CHEST_ID, KEY, FINGERPRINT))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage(ChestOrderPlacer.MSG_XP_IDS_NOT_UUID)
                .extracting("field").isEqualTo("studentId");
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("DEC-033: a chest with an XP prize and a course that is not a UUID is a 400 before the draw")
    void place_should_rejectAnXpChest_whenTheCourseIsNotAUuid() {
        givenPrizes("COURSE_PROG4_2026", STUDENT, List.of(xpPrize()));

        assertThatThrownBy(() -> placer.place(ORG_A, "COURSE_PROG4_2026", STUDENT, CHEST_ID, KEY, FINGERPRINT))
                .isInstanceOf(InvalidRequestException.class)
                .extracting("field").isEqualTo("courseId");
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("A chest without XP prizes is still bought with ids that are not UUIDs")
    void place_should_acceptNonUuidIds_whenTheChestHasNoXp() {
        ChestRewardEntity shield = prize(31L, ItemType.SHIELD, null, null);
        givenPrizes("COURSE_PROG4_2026", "student-1", List.of(shield));
        when(drawer.draw(any(), eq(List.of(shield)))).thenReturn(new ChestDrawResult(shield, ChestRarity.EPIC));

        OrderEntity saved = placer.place(ORG_A, "COURSE_PROG4_2026", "student-1", CHEST_ID, KEY, FINGERPRINT);

        assertThat(saved.getStudentId()).isEqualTo("student-1");
    }

    @Test
    @DisplayName("A chest with an XP prize accepts UUIDs in upper case")
    void place_should_acceptUpperCaseUuids_forAnXpChest() {
        String course = COURSE.toUpperCase();
        String student = STUDENT.toUpperCase();
        ChestRewardEntity xp = xpPrize();
        givenPrizes(course, student, List.of(xp));
        when(drawer.draw(any(), eq(List.of(xp)))).thenReturn(new ChestDrawResult(xp, ChestRarity.EPIC));

        assertThat(placer.place(ORG_A, course, student, CHEST_ID, KEY, FINGERPRINT).getCourseId()).isEqualTo(course);
    }

    @Test
    @DisplayName("A life prize with no lives counts as one life")
    void place_should_countOneLife_whenTheCopyHasNone() {
        ChestRewardEntity life = prize(32L, ItemType.LIFE, null, null);
        givenPrizes(List.of(life));
        when(drawer.draw(chest, List.of(life))).thenReturn(new ChestDrawResult(life, ChestRarity.EPIC));

        assertThat(place().getQuantity()).isEqualTo(1);
    }

    @Test
    @DisplayName("Ids longer than 36 characters are a 400 before locking the chest")
    void place_should_rejectLongIds_beforeTheLock() {
        assertThatThrownBy(() -> placer.place(ORG_A, COURSE, "s".repeat(37), CHEST_ID, KEY, FINGERPRINT))
                .isInstanceOf(InvalidRequestException.class);
        verifyNoInteractions(chestRepository, drawer, limitGuard);
    }

    @Test
    @DisplayName("A missing, deleted or foreign chest is a 404 and nothing is saved")
    void place_should_reject_aMissingChest() {
        when(chestRepository.findForUpdate(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.empty());

        assertThatThrownBy(this::place).isInstanceOf(ChestNotFoundException.class);
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @ParameterizedTest
    @EnumSource(value = ChestStatus.class, names = {"DRAFT", "DEACTIVATED"})
    @DisplayName("A chest that is not published is a 404 and nothing is saved")
    void place_should_reject_anUnpublishedChest(ChestStatus status) {
        chest.setStatus(status);
        when(chestRepository.findForUpdate(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.of(chest));

        assertThatThrownBy(this::place).isInstanceOf(ChestNotFoundException.class);
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("A key already used under the lock signals the concurrent purchase before counting")
    void place_should_signalAConcurrentKey() {
        when(chestRepository.findForUpdate(ORG_A, CHEST_ID, COURSE)).thenReturn(Optional.of(chest));
        when(orderRepository.findByOrganizationIdAndIdempotencyKeyAndStudentId(ORG_A, KEY, STUDENT))
                .thenReturn(Optional.of(OrderEntity.builder().id(54L).build()));

        assertThatThrownBy(this::place).isInstanceOf(ConcurrentPurchaseKeyException.class);
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("A TTL boost prize with the flag off is a 409 before the limit and the draw")
    void place_should_reject_aTtlBoostPrize() {
        givenPrizes(List.of(prize(31L, ItemType.SHIELD, null, null), prize(33L, ItemType.BOOST_XP, BoostMode.TTL, null)));

        assertThatThrownBy(this::place).isInstanceOf(TtlBoostUnavailableException.class);
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("A coins prize with its flag off is a 400 before the limit and the draw, even if it is not drawn")
    void place_should_reject_aCoinsPrize_whenItsFlagIsOff() {
        placer = new ChestOrderPlacer(chestRepository, rewardRepository, orderRepository, drawRepository, limitGuard,
                drawer, new TtlBoostPolicy(false), new ChestCoinPrizePolicy(false), new ChestXpPrizePolicy(true));
        ChestRewardEntity coins = ChestRewardEntity.builder().id(33L).chestId(CHEST_ID).rarity(ChestRarity.RARE)
                .position(1).rewardKind(ChestRewardKind.COINS).coinAmount(150).itemValue(150).build();
        givenPrizes(List.of(prize(31L, ItemType.SHIELD, null, null), coins));

        assertThatThrownBy(this::place).isInstanceOf(InvalidRequestException.class)
                .hasMessage(ChestPrizeResolver.MSG_COINS_UNAVAILABLE);
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("An XP prize with its flag off is a 400 before the limit and the draw")
    void place_should_reject_anXpPrize_whenItsFlagIsOff() {
        placer = new ChestOrderPlacer(chestRepository, rewardRepository, orderRepository, drawRepository, limitGuard,
                drawer, new TtlBoostPolicy(false), new ChestCoinPrizePolicy(true), new ChestXpPrizePolicy(false));
        ChestRewardEntity xp = ChestRewardEntity.builder().id(34L).chestId(CHEST_ID).rarity(ChestRarity.EPIC)
                .position(0).rewardKind(ChestRewardKind.XP).xpAmount(300).build();
        givenPrizes(List.of(xp));

        assertThatThrownBy(this::place).isInstanceOf(InvalidRequestException.class)
                .hasMessage(ChestPrizeResolver.MSG_XP_UNAVAILABLE);
        verifyNoInteractions(drawer, limitGuard);
        assertNothingSaved();
    }

    @Test
    @DisplayName("The limit reached is a 422 before the draw")
    void place_should_reject_whenTheLimitIsReached() {
        ChestRewardEntity shield = prize(31L, ItemType.SHIELD, null, null);
        givenPrizes(List.of(shield));
        org.mockito.Mockito.doThrow(new ChestLimitReachedException(CHEST_ID, 1, ChestLimitPeriod.DAY))
                .when(limitGuard).check(chest, STUDENT);

        assertThatThrownBy(this::place).isInstanceOf(ChestLimitReachedException.class);
        verifyNoInteractions(drawer);
        assertNothingSaved();
    }

    @Test
    @DisplayName("Nothing to draw is a 404 and nothing is saved")
    void place_should_translateNothingToDraw_toNotFound() {
        givenPrizes(List.of());
        when(drawer.draw(chest, List.of())).thenThrow(new ChestInvalidParametersException(List.of()));

        assertThatThrownBy(this::place).isInstanceOf(ChestNotFoundException.class);
        assertNothingSaved();
    }
}
