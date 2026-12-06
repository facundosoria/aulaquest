package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestOrderDrawEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence contract for chest order draws and order kind discrimination,
 * tested on H2 (US-12004 T01 / Task #12016).
 */
@DataJpaTest
@DisplayName("Chest order draw persistence and order discrimination")
public class ChestOrderDrawRepositoryTest {

    /**
     * Test course cohort identifier.
     */
    private static final String COURSE_ID = "COURSE_PROG4_2026";

    /**
     * Test student identifier.
     */
    private static final String STUDENT_ID = "STUDENT_101";

    private static final Set<OrderStatus> ACTIVE_PURCHASE_STATUSES = EnumSet.of(OrderStatus.CONFIRMED,
            OrderStatus.CREATED, OrderStatus.HOLD_REQUESTED, OrderStatus.HOLD_GRANTED,
            OrderStatus.ITEM_PROVISION_REQUESTED, OrderStatus.ITEM_PROVISIONED);

    /**
     * Repository for purchase orders.
     */
    @Autowired
    private OrderRepository orderRepository;

    /**
     * Repository for chest order draws.
     */
    @Autowired
    private ChestOrderDrawRepository drawRepository;

    /**
     * Repository for chests.
     */
    @Autowired
    private ChestRepository chestRepository;

    /**
     * Repository for chest rewards.
     */
    @Autowired
    private ChestRewardRepository rewardRepository;

    /**
     * Repository for course catalog offers.
     */
    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    /**
     * JPA entity manager for flushes and cache evictions.
     */
    @Autowired
    private EntityManager entityManager;

    @Test
    void directOrder_should_defaultToDirectKind_and_requireOfferId() {
        OrderEntity directOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .offerId(1L)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-direct-1")
                .build();

        OrderEntity saved = orderRepository.saveAndFlush(directOrder);
        entityManager.clear();

        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getOrderKind()).isEqualTo(OrderKind.DIRECT);
        assertThat(reloaded.getOfferId()).isEqualTo(1L);
        assertThat(reloaded.getChestId()).isNull();
    }

    @Test
    void chestOrder_should_storeChestKind_and_allowNullOfferId() {
        ChestEntity chest = createChest("Cofre de Bronce", 150);
        OrderEntity chestOrder = OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .offerId(null)
                .appliedPrice(new BigDecimal("150.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-chest-1")
                .build();

        OrderEntity saved = orderRepository.saveAndFlush(chestOrder);
        entityManager.clear();

        OrderEntity reloaded = orderRepository.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.getOrderKind()).isEqualTo(OrderKind.CHEST);
        assertThat(reloaded.getChestId()).isEqualTo(chest.getId());
        assertThat(reloaded.getOfferId()).isNull();
    }

    @Test
    void drawSave_should_persistFrozenItemSnapshot_and_references() {
        ChestEntity chest = createChest("Cofre de Plata", 300);
        CourseCatalogOfferEntity offer = createShieldOffer();
        ChestRewardEntity reward = createReward(chest.getId(), offer, ChestRarity.RARE, 0);

        OrderEntity order = orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .appliedPrice(new BigDecimal("300.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-draw-1")
                .build());

        AuctionItemSnapshot snapshot = AuctionItemSnapshot.fromOffer(offer);

        ChestOrderDrawEntity draw = ChestOrderDrawEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderId(order.getId())
                .chestId(chest.getId())
                .rewardId(reward.getId())
                .chestName(chest.getName())
                .rewardName(offer.getCustomName())
                .rarity(ChestRarity.RARE)
                .itemValue(offer.getCoinPrice())
                .itemSnapshot(snapshot)
                .build();

        ChestOrderDrawEntity savedDraw = drawRepository.saveAndFlush(draw);
        entityManager.clear();

        ChestOrderDrawEntity loaded = drawRepository.findById(savedDraw.getId()).orElseThrow();
        assertThat(loaded.getOrderId()).isEqualTo(order.getId());
        assertThat(loaded.getChestId()).isEqualTo(chest.getId());
        assertThat(loaded.getRewardId()).isEqualTo(reward.getId());
        assertThat(loaded.getChestName()).isEqualTo("Cofre de Plata");
        assertThat(loaded.getRewardName()).isEqualTo("Escudo de prueba");
        assertThat(loaded.getRarity()).isEqualTo(ChestRarity.RARE);
        assertThat(loaded.getItemValue()).isEqualTo(80);
        assertThat(loaded.getItemSnapshot()).isNotNull();
        assertThat(loaded.getItemSnapshot().getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(loaded.getItemSnapshot().getCharges()).isEqualTo(3);
        assertThat(loaded.getItemSnapshot().getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
    }

    @Test
    void draw_should_remainUnchanged_when_sourceOfferAndRewardAreEditedOrDeleted() {
        ChestEntity chest = createChest("Cofre Mágico", 200);
        CourseCatalogOfferEntity offer = createShieldOffer();
        ChestRewardEntity reward = createReward(chest.getId(), offer, ChestRarity.EPIC, 0);

        OrderEntity order = orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .appliedPrice(new BigDecimal("200.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-frozen-1")
                .build());

        ChestOrderDrawEntity draw = drawRepository.saveAndFlush(ChestOrderDrawEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderId(order.getId())
                .chestId(chest.getId())
                .rewardId(reward.getId())
                .chestName(chest.getName())
                .rewardName(offer.getCustomName())
                .rarity(ChestRarity.EPIC)
                .itemValue(offer.getCoinPrice())
                .itemSnapshot(AuctionItemSnapshot.fromOffer(offer))
                .build());

        // Mutate and delete source offer and reward
        offer.setCustomName("Escudo modificado");
        offer.setCoinPrice(999);
        offer.setDeleted(true);
        offerRepository.saveAndFlush(offer);

        reward.setDeleted(true);
        reward.setRarity(ChestRarity.LEGENDARY);
        rewardRepository.saveAndFlush(reward);

        entityManager.clear();

        // The persisted draw MUST remain completely intact
        ChestOrderDrawEntity reloadedDraw = drawRepository.findByOrganizationIdAndOrderId(TestOrganizations.ORG_A, order.getId()).orElseThrow();
        assertThat(reloadedDraw.getRewardName()).isEqualTo("Escudo de prueba");
        assertThat(reloadedDraw.getItemValue()).isEqualTo(80);
        assertThat(reloadedDraw.getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(reloadedDraw.getItemSnapshot().getItemName()).isEqualTo("Escudo de prueba");
    }

    @Test
    void drawSave_should_enforceUniqueOrderId() {
        ChestEntity chest = createChest("Cofre Único", 100);
        CourseCatalogOfferEntity offer = createShieldOffer();
        ChestRewardEntity rewardA = createReward(chest.getId(), offer, ChestRarity.COMMON, 0);
        ChestRewardEntity rewardB = createReward(chest.getId(), offer, ChestRarity.RARE, 1);

        OrderEntity order = orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-unique-1")
                .build());

        drawRepository.saveAndFlush(ChestOrderDrawEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderId(order.getId())
                .chestId(chest.getId())
                .rewardId(rewardA.getId())
                .chestName("Cofre Único")
                .rewardName("Premio A")
                .rarity(ChestRarity.COMMON)
                .itemSnapshot(AuctionItemSnapshot.builder().itemName("Premio A").itemType(ItemType.LIFE).livesGranted(1).build())
                .build());

        ChestOrderDrawEntity duplicate = ChestOrderDrawEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderId(order.getId())
                .chestId(chest.getId())
                .rewardId(rewardB.getId())
                .chestName("Cofre Único")
                .rewardName("Premio B")
                .rarity(ChestRarity.RARE)
                .itemSnapshot(AuctionItemSnapshot.builder().itemName("Premio B").itemType(ItemType.LIFE).livesGranted(2).build())
                .build();

        assertThatThrownBy(() -> drawRepository.saveAndFlush(duplicate))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("US-12004 T05: a loaded draw changed and flushed keeps its row as it was saved")
    void draw_should_neverBeUpdated_when_aLoadedDrawIsChanged() {
        ChestEntity chest = createChest("Cofre Inmutable", 120);
        CourseCatalogOfferEntity offer = createShieldOffer();
        ChestRewardEntity reward = createReward(chest.getId(), offer, ChestRarity.RARE, 0);
        OrderEntity order = orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .appliedPrice(new BigDecimal("120.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-immutable-1")
                .build());
        Long drawId = drawRepository.saveAndFlush(ChestOrderDrawEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderId(order.getId())
                .chestId(chest.getId())
                .rewardId(reward.getId())
                .chestName(chest.getName())
                .rewardName(offer.getCustomName())
                .rarity(ChestRarity.RARE)
                .itemValue(offer.getCoinPrice())
                .itemSnapshot(AuctionItemSnapshot.fromOffer(offer))
                .build()).getId();
        entityManager.clear();

        ChestOrderDrawEntity loaded = drawRepository.findById(drawId).orElseThrow();
        ReflectionTestUtils.setField(loaded, "rarity", ChestRarity.LEGENDARY);
        ReflectionTestUtils.setField(loaded, "rewardName", "Premio cambiado");
        ReflectionTestUtils.setField(loaded, "itemSnapshot",
                loaded.getItemSnapshot().toBuilder().charges(9).itemName("Premio cambiado").build());
        entityManager.flush();
        entityManager.clear();

        ChestOrderDrawEntity reloaded = drawRepository.findById(drawId).orElseThrow();
        assertThat(reloaded.getRarity()).isEqualTo(ChestRarity.RARE);
        assertThat(reloaded.getRewardName()).isEqualTo("Escudo de prueba");
        assertThat(reloaded.getItemSnapshot().getCharges()).isEqualTo(3);
        assertThat(reloaded.getItemSnapshot().getItemName()).isEqualTo("Escudo de prueba");
        assertThat(reloaded.getUpdatedAt()).isEqualTo(reloaded.getCreatedAt());
    }

    @Test
    @DisplayName("US-12004 T05 QA: saving a detached, changed draw with the repository keeps the stored row")
    void draw_should_neverBeUpdated_when_aDetachedDrawIsSaved() {
        ChestEntity chest = createChest("Cofre Desconectado", 130);
        CourseCatalogOfferEntity offer = createShieldOffer();
        ChestRewardEntity reward = createReward(chest.getId(), offer, ChestRarity.EPIC, 0);
        OrderEntity order = orderRepository.saveAndFlush(OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .chestId(chest.getId())
                .appliedPrice(new BigDecimal("130.00"))
                .status(OrderStatus.CREATED)
                .idempotencyKey("idem-immutable-2")
                .build());
        Long drawId = drawRepository.saveAndFlush(ChestOrderDrawEntity.builder().organizationId(TestOrganizations.ORG_A)
                .orderId(order.getId())
                .chestId(chest.getId())
                .rewardId(reward.getId())
                .chestName(chest.getName())
                .rewardName(offer.getCustomName())
                .rarity(ChestRarity.EPIC)
                .itemValue(offer.getCoinPrice())
                .itemSnapshot(AuctionItemSnapshot.fromOffer(offer))
                .build()).getId();
        entityManager.clear();

        ChestOrderDrawEntity detached = drawRepository.findById(drawId).orElseThrow();
        entityManager.clear();
        ReflectionTestUtils.setField(detached, "rarity", ChestRarity.COMMON);
        drawRepository.saveAndFlush(detached);
        entityManager.clear();

        assertThat(drawRepository.findById(drawId).orElseThrow().getRarity()).isEqualTo(ChestRarity.EPIC);
        assertThat(drawRepository.findAll()).filteredOn(draw -> draw.getOrderId().equals(order.getId())).hasSize(1);
    }

    private ChestEntity createChest(String name, int price) {
        return chestRepository.saveAndFlush(ChestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .createdBy("prof-1")
                .name(name)
                .coinPrice(price)
                .build());
    }

    private CourseCatalogOfferEntity createShieldOffer() {
        return offerRepository.saveAndFlush(CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("SHIELD_TEMPLATE")
                .itemType(ItemType.SHIELD)
                .customName("Escudo de prueba")
                .coinPrice(80)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.ALL)
                .build());
    }

    private ChestRewardEntity createReward(Long chestId, CourseCatalogOfferEntity offer, ChestRarity rarity, int pos) {
        return rewardRepository.saveAndFlush(ChestRewardEntity.builder().organizationId(TestOrganizations.ORG_A)
                .chestId(chestId)
                .rewardKind(ChestRewardKind.ITEM)
                .rarity(rarity)
                .position(pos)
                .sourceOfferId(offer.getId())
                .itemValue(offer.getCoinPrice())
                .itemSnapshot(AuctionItemSnapshot.fromOffer(offer))
                .build());
    }
}
