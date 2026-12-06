package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestLimitPeriod;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.LocalDateTime;
import java.util.List;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Persistence contract of chests and their prizes, shared by H2 and the PostgreSQL subclass
 * (US #12002 T01, Task #12005).
 */
@DataJpaTest
@DisplayName("Chest persistence and frozen prize copies")
public class ChestRepositoryTest {

    @Autowired
    private ChestRepository chestRepository;

    @Autowired
    private ChestRewardRepository rewardRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    @Test
    void save_should_applyPhaseOneDefaults_when_builtWithRequiredFieldsOnly() {
        ChestEntity loaded = reload(chest("cohort-a"));

        assertDefaults(loaded);
    }

    @Test
    void save_should_applyPhaseOneDefaults_when_createdWithSetters() {
        ChestEntity chest = new ChestEntity();
        chest.setOrganizationId(TestOrganizations.ORG_A);
        chest.setCourseId("cohort-a");
        chest.setCreatedBy("professor-a");
        chest.setName("Cofre de bronce");
        chest.setCoinPrice(100);

        ChestEntity loaded = reload(chest);

        assertDefaults(loaded);
    }

    @Test
    void save_should_applyPhaseOneDefaults_when_defaultsClearedToNull() {
        ChestEntity chest = chest("cohort-a");
        chest.setStatus(null);
        chest.setWeightCommon(null);
        chest.setWeightRare(null);
        chest.setWeightEpic(null);
        chest.setWeightLegendary(null);
        chest.setShowProbabilities(null);
        chest.setIconShape(null);
        chest.setIconVariant(null);
        chest.setDeleted(null);

        ChestEntity loaded = reload(chest);

        assertDefaults(loaded);
    }

    @Test
    void rewardSave_should_applyDefaults_and_refreshUpdatedAt() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        ChestRewardEntity reward = reward(chestId, shieldOffer(), ChestRarity.COMMON, 0);
        reward.setRewardKind(null);
        reward.setDeleted(null);

        ChestRewardEntity saved = rewardRepository.saveAndFlush(reward);
        entityManager.clear();

        ChestRewardEntity loaded = rewardRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getRewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(loaded.getDeleted()).isFalse();

        var createdAt = loaded.getCreatedAt();
        loaded.setRarity(ChestRarity.LEGENDARY);
        ChestRewardEntity updated = rewardRepository.saveAndFlush(loaded);
        assertThat(updated.getRarity()).isEqualTo(ChestRarity.LEGENDARY);
        assertThat(updated.getCreatedAt()).isEqualTo(createdAt);
        // createdAt was read back rounded to microseconds; updatedAt still has nanoseconds.
        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(createdAt.minusNanos(1_000));
    }

    @Test
    void save_should_keepExplicitValues() {
        ChestEntity chest = chest("cohort-a");
        chest.setDescription("Premios del parcial");
        chest.setStatus(ChestStatus.PUBLISHED);
        chest.setWeightCommon(50);
        chest.setWeightRare(30);
        chest.setWeightEpic(15);
        chest.setWeightLegendary(5);
        chest.setShowProbabilities(false);
        chest.setMaxPerStudent(2);
        chest.setLimitPeriod(ChestLimitPeriod.WEEK);

        ChestEntity loaded = reload(chest);

        assertThat(loaded.getDescription()).isEqualTo("Premios del parcial");
        assertThat(loaded.getStatus()).isEqualTo(ChestStatus.PUBLISHED);
        assertThat(loaded.getWeightCommon()).isEqualTo(50);
        assertThat(loaded.getWeightRare()).isEqualTo(30);
        assertThat(loaded.getWeightEpic()).isEqualTo(15);
        assertThat(loaded.getWeightLegendary()).isEqualTo(5);
        assertThat(loaded.getShowProbabilities()).isFalse();
        assertThat(loaded.getMaxPerStudent()).isEqualTo(2);
        assertThat(loaded.getLimitPeriod()).isEqualTo(ChestLimitPeriod.WEEK);
    }

    @Test
    void save_should_refreshUpdatedAt_and_keepCreatedAt_when_modified() {
        ChestEntity saved = chestRepository.saveAndFlush(chest("cohort-a"));
        var createdAt = saved.getCreatedAt();
        var firstUpdate = saved.getUpdatedAt();

        saved.setName("Cofre de plata");
        ChestEntity updated = chestRepository.saveAndFlush(saved);

        assertThat(updated.getCreatedAt()).isEqualTo(createdAt);
        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(firstUpdate);
        assertThat(updated.getVersion()).isEqualTo(1L);
    }

    @Test
    void version_should_rejectSecondWriter_when_bothReadSameVersion() {
        Long id;
        try (EntityManager setup = entityManagerFactory.createEntityManager()) {
            setup.getTransaction().begin();
            ChestEntity chest = chest("cohort-a");
            setup.persist(chest);
            setup.getTransaction().commit();
            id = chest.getId();
        }
        try (EntityManager first = entityManagerFactory.createEntityManager();
             EntityManager second = entityManagerFactory.createEntityManager()) {
            first.getTransaction().begin();
            second.getTransaction().begin();
            ChestEntity firstCopy = first.find(ChestEntity.class, id);
            ChestEntity secondCopy = second.find(ChestEntity.class, id);
            firstCopy.setCoinPrice(150);
            secondCopy.setCoinPrice(200);
            first.getTransaction().commit();
            assertThatThrownBy(second::flush).isInstanceOf(OptimisticLockException.class);
            second.getTransaction().rollback();
        } finally {
            try (EntityManager cleanup = entityManagerFactory.createEntityManager()) {
                cleanup.getTransaction().begin();
                cleanup.remove(cleanup.find(ChestEntity.class, id));
                cleanup.getTransaction().commit();
            }
        }
    }

    @Test
    void courseLookups_should_skipDeletedAndForeignChests() {
        ChestEntity visible = chestRepository.save(chest("cohort-a"));
        ChestEntity deleted = chest("cohort-a");
        deleted.setDeleted(true);
        deleted = chestRepository.save(deleted);
        ChestEntity foreign = chestRepository.save(chest("cohort-b"));
        entityManager.flush();
        entityManager.clear();

        assertThat(chestRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_A, "cohort-a"))
                .extracting(ChestEntity::getId).containsExactly(visible.getId());
        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_A, visible.getId(), "cohort-a")).isPresent();
        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_A, deleted.getId(), "cohort-a")).isEmpty();
        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_A, foreign.getId(), "cohort-a")).isEmpty();
    }

    @Test
    void lookups_should_notSeeTheChestsOfAnotherOrganization_likeMissingOnes() {
        ChestEntity ofA = chestRepository.save(chest("cohort-a"));
        ChestEntity ofB = chest("cohort-a");
        ofB.setOrganizationId(TestOrganizations.ORG_B);
        ofB = chestRepository.save(ofB);
        ChestRewardEntity prizeOfA = reward(ofA.getId(), shieldOffer(), ChestRarity.COMMON, 0);
        rewardRepository.save(prizeOfA);
        entityManager.flush();
        entityManager.clear();

        assertThat(chestRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(TestOrganizations.ORG_B, "cohort-a"))
                .extracting(ChestEntity::getId).containsExactly(ofB.getId());
        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_B, ofA.getId(), "cohort-a")).isEmpty();
        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(
                TestOrganizations.ORG_A, ofB.getId(), "cohort-a")).isEmpty();
        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                TestOrganizations.ORG_B, ofA.getId())).isEmpty();
        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                TestOrganizations.ORG_A, ofA.getId())).hasSize(1);
    }

    @Test
    void rewardSave_should_keepCopy_when_sourceOfferChanges() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        CourseCatalogOfferEntity offer = offerRepository.save(shieldOffer());
        ChestRewardEntity reward = rewardRepository.save(reward(chestId, offer, ChestRarity.RARE, 0));
        entityManager.flush();

        offer.setCustomName("Escudo renombrado");
        offer.setCharges(5);
        offer.setCoinPrice(200);
        offer.setDeleted(true);
        offerRepository.saveAndFlush(offer);
        entityManager.clear();

        ChestRewardEntity loaded = rewardRepository.findById(reward.getId()).orElseThrow();
        assertThat(loaded.getChestId()).isEqualTo(chestId);
        assertThat(loaded.getRewardKind()).isEqualTo(ChestRewardKind.ITEM);
        assertThat(loaded.getRarity()).isEqualTo(ChestRarity.RARE);
        assertThat(loaded.getPosition()).isZero();
        assertThat(loaded.getSourceOfferId()).isEqualTo(offer.getId());
        assertThat(loaded.getItemValue()).isEqualTo(80);
        assertThat(loaded.getDeleted()).isFalse();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
        AuctionItemSnapshot copy = loaded.getItemSnapshot();
        assertThat(copy.getItemType()).isEqualTo(ItemType.SHIELD);
        assertThat(copy.getItemName()).isEqualTo("Escudo de bronce");
        assertThat(copy.getTemplateId()).isEqualTo("tpl-shield");
        assertThat(copy.getCharges()).isEqualTo(3);
        assertThat(copy.getApplicableChallenges()).isEqualTo(ChallengeApplicability.ALL);
        CourseCatalogOfferEntity reloadedOffer = offerRepository.findById(offer.getId()).orElseThrow();
        assertThat(reloadedOffer.getTotalStock()).isEqualTo(10);
        assertThat(reloadedOffer.getAvailableStock()).isEqualTo(10);
    }

    @Test
    void rewardSave_should_keepLivesGranted_when_lifeOffer() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        CourseCatalogOfferEntity life = CourseCatalogOfferEntity.builder().organizationId(ORG_A)
                .id(7L).courseId("cohort-a").templateId("tpl-life").itemType(ItemType.LIFE)
                .customName("Vida extra").coinPrice(150).livesGranted(1).active(true).deleted(false)
                .build();

        ChestRewardEntity saved = rewardRepository.saveAndFlush(reward(chestId, life, ChestRarity.EPIC, 0));
        entityManager.clear();

        ChestRewardEntity loaded = rewardRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getItemSnapshot().getItemType()).isEqualTo(ItemType.LIFE);
        assertThat(loaded.getItemSnapshot().getLivesGranted()).isEqualTo(1);
        assertThat(loaded.getItemValue()).isEqualTo(150);
    }

    @Test
    void rewardSave_should_keepTheAmount_andNoCopy_when_coinsPrize() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        ChestRewardEntity coins = ChestRewardEntity.builder()
                .organizationId(TestOrganizations.ORG_A).chestId(chestId).rewardKind(ChestRewardKind.COINS)
                .rarity(ChestRarity.RARE).position(0).coinAmount(120).itemValue(120)
                .build();

        ChestRewardEntity saved = rewardRepository.saveAndFlush(coins);
        entityManager.clear();

        ChestRewardEntity loaded = rewardRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getRewardKind()).isEqualTo(ChestRewardKind.COINS);
        assertThat(loaded.isCoins()).isTrue();
        assertThat(loaded.getCoinAmount()).isEqualTo(120);
        assertThat(loaded.getItemValue()).isEqualTo(120);
        assertThat(loaded.getSourceOfferId()).isNull();
        assertThat(loaded.getItemSnapshot()).isNull();
    }

    @Test
    void rewardSave_should_keepTheAmount_andNoCopyNorValue_when_xpPrize() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        ChestRewardEntity xp = ChestRewardEntity.builder()
                .organizationId(TestOrganizations.ORG_A).chestId(chestId).rewardKind(ChestRewardKind.XP)
                .rarity(ChestRarity.LEGENDARY).position(0).xpAmount(300)
                .build();

        ChestRewardEntity saved = rewardRepository.saveAndFlush(xp);
        entityManager.clear();

        ChestRewardEntity loaded = rewardRepository.findById(saved.getId()).orElseThrow();
        assertThat(loaded.getRewardKind()).isEqualTo(ChestRewardKind.XP);
        assertThat(loaded.isXp()).isTrue();
        assertThat(loaded.getXpAmount()).isEqualTo(300);
        assertThat(loaded.getItemValue()).isNull();
        assertThat(loaded.getCoinAmount()).isNull();
        assertThat(loaded.getSourceOfferId()).isNull();
        assertThat(loaded.getItemSnapshot()).isNull();
    }

    @Test
    void rewardLookup_should_returnByPosition_withoutDeleted() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        Long otherChestId = chestRepository.save(chest("cohort-a")).getId();
        CourseCatalogOfferEntity offer = shieldOffer();
        ChestRewardEntity second = rewardRepository.save(reward(chestId, offer, ChestRarity.COMMON, 2));
        ChestRewardEntity first = rewardRepository.save(reward(chestId, offer, ChestRarity.COMMON, 0));
        ChestRewardEntity removed = reward(chestId, offer, ChestRarity.COMMON, 1);
        removed.setDeleted(true);
        removed = rewardRepository.save(removed);
        rewardRepository.save(reward(otherChestId, offer, ChestRarity.COMMON, 0));
        entityManager.flush();
        entityManager.clear();

        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                TestOrganizations.ORG_A, chestId))
                .extracting(ChestRewardEntity::getId).containsExactly(first.getId(), second.getId());
        assertThat(rewardRepository.findById(removed.getId())).isPresent();
    }

    @Test
    void rewardLookup_should_orderEqualPositionsById() {
        Long chestId = chestRepository.save(chest("cohort-a")).getId();
        CourseCatalogOfferEntity offer = shieldOffer();
        ChestRewardEntity savedFirst = rewardRepository.save(reward(chestId, offer, ChestRarity.COMMON, 0));
        ChestRewardEntity savedSecond = rewardRepository.save(reward(chestId, offer, ChestRarity.EPIC, 0));
        entityManager.flush();
        entityManager.clear();

        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                TestOrganizations.ORG_A, chestId))
                .extracting(ChestRewardEntity::getId).containsExactly(savedFirst.getId(), savedSecond.getId());
    }

    @Test
    void rewardBatch_should_returnThePrizesOfSeveralChests_withoutDeleted_orderedByChestAndPosition() {
        Long firstChest = chestRepository.save(chest("cohort-a")).getId();
        Long secondChest = chestRepository.save(chest("cohort-a")).getId();
        Long otherChest = chestRepository.save(chest("cohort-a")).getId();
        CourseCatalogOfferEntity offer = shieldOffer();
        ChestRewardEntity secondA = rewardRepository.save(reward(secondChest, offer, ChestRarity.COMMON, 0));
        ChestRewardEntity firstB = rewardRepository.save(reward(firstChest, offer, ChestRarity.COMMON, 1));
        ChestRewardEntity firstA = rewardRepository.save(reward(firstChest, offer, ChestRarity.RARE, 0));
        ChestRewardEntity removed = reward(firstChest, offer, ChestRarity.COMMON, 2);
        removed.setDeleted(true);
        rewardRepository.save(removed);
        rewardRepository.save(reward(otherChest, offer, ChestRarity.COMMON, 0));
        entityManager.flush();
        entityManager.clear();

        assertThat(rewardRepository.findByOrganizationIdAndChestIdInAndDeletedFalseOrderByChestIdAscPositionAscIdAsc(ORG_A,
                List.of(secondChest, firstChest)))
                .extracting(ChestRewardEntity::getId)
                .containsExactly(firstA.getId(), firstB.getId(), secondA.getId());
    }

    @Test
    void publishedOfCourse_should_skipDraftsDeactivatedDeletedAndForeign_orderedById() {
        ChestEntity first = chestRepository.save(withStatus("cohort-a", ChestStatus.PUBLISHED));
        chestRepository.save(withStatus("cohort-a", ChestStatus.DRAFT));
        chestRepository.save(withStatus("cohort-a", ChestStatus.DEACTIVATED));
        ChestEntity deleted = withStatus("cohort-a", ChestStatus.PUBLISHED);
        deleted.setDeleted(true);
        chestRepository.save(deleted);
        ChestEntity second = chestRepository.save(withStatus("cohort-a", ChestStatus.PUBLISHED));
        chestRepository.save(withStatus("cohort-b", ChestStatus.PUBLISHED));
        entityManager.flush();
        touch(first.getId(), LocalDateTime.of(2026, 10, 22, 10, 0));
        touch(second.getId(), LocalDateTime.of(2026, 10, 20, 10, 0));

        assertThat(chestRepository.findByOrganizationIdAndCourseIdAndStatusAndDeletedFalseOrderByIdAsc(ORG_A,
                "cohort-a", ChestStatus.PUBLISHED))
                .extracting(ChestEntity::getId).containsExactly(first.getId(), second.getId());
    }

    private static ChestEntity withStatus(String courseId, ChestStatus status) {
        ChestEntity chest = chest(courseId);
        chest.setStatus(status);
        return chest;
    }

    private void touch(Long chestId, LocalDateTime updatedAt) {
        entityManager.createQuery("update ChestEntity c set c.updatedAt = :at where c.id = :id")
                .setParameter("at", updatedAt).setParameter("id", chestId).executeUpdate();
        entityManager.clear();
    }

    private ChestEntity reload(ChestEntity chest) {
        Long id = chestRepository.saveAndFlush(chest).getId();
        entityManager.clear();
        return chestRepository.findById(id).orElseThrow();
    }

    private static void assertDefaults(ChestEntity loaded) {
        assertThat(loaded.getId()).isNotNull();
        assertThat(loaded.getCourseId()).isEqualTo("cohort-a");
        assertThat(loaded.getCreatedBy()).isEqualTo("professor-a");
        assertThat(loaded.getName()).isEqualTo("Cofre de bronce");
        assertThat(loaded.getDescription()).isNull();
        assertThat(loaded.getCoinPrice()).isEqualTo(100);
        assertThat(loaded.getStatus()).isEqualTo(ChestStatus.DRAFT);
        assertThat(loaded.getWeightCommon()).isEqualTo(ChestEntity.DEFAULT_WEIGHT_COMMON).isEqualTo(60);
        assertThat(loaded.getWeightRare()).isEqualTo(ChestEntity.DEFAULT_WEIGHT_RARE).isEqualTo(25);
        assertThat(loaded.getWeightEpic()).isEqualTo(ChestEntity.DEFAULT_WEIGHT_EPIC).isEqualTo(12);
        assertThat(loaded.getWeightLegendary()).isEqualTo(ChestEntity.DEFAULT_WEIGHT_LEGENDARY).isEqualTo(3);
        assertThat(loaded.getShowProbabilities()).isTrue();
        assertThat(loaded.getIconShape()).isEqualTo(ItemIcon.DEFAULT_SHAPE);
        assertThat(loaded.getIconVariant()).isEqualTo(ItemIcon.DEFAULT_VARIANT);
        assertThat(loaded.getMaxPerStudent()).isNull();
        assertThat(loaded.getLimitPeriod()).isNull();
        assertThat(loaded.getDeleted()).isFalse();
        assertThat(loaded.getVersion()).isZero();
        assertThat(loaded.getCreatedAt()).isNotNull();
        assertThat(loaded.getUpdatedAt()).isNotNull();
    }

    private static ChestRewardEntity reward(Long chestId, CourseCatalogOfferEntity offer,
                                            ChestRarity rarity, int position) {
        return ChestRewardEntity.builder()
                .organizationId(TestOrganizations.ORG_A).chestId(chestId).rarity(rarity).position(position)
                .sourceOfferId(offer.getId()).itemValue(offer.getCoinPrice())
                .itemSnapshot(AuctionItemSnapshot.fromOffer(offer))
                .build();
    }

    private static CourseCatalogOfferEntity shieldOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId("cohort-a").templateId("tpl-shield").itemType(ItemType.SHIELD)
                .customName("Escudo de bronce").coinPrice(80).totalStock(10).availableStock(10)
                .charges(3).applicableChallenges(ChallengeApplicability.ALL).active(true).deleted(false)
                .build();
    }

    private static ChestEntity chest(String courseId) {
        return ChestEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(courseId).createdBy("professor-a").name("Cofre de bronce").coinPrice(100)
                .build();
    }

    @Test
    void findForUpdate_should_lockTheChestOfTheCourse_withoutDeletedOrForeign() {
        ChestEntity visible = chestRepository.save(chest("cohort-a"));
        ChestEntity deleted = chest("cohort-a");
        deleted.setDeleted(true);
        deleted = chestRepository.save(deleted);
        ChestEntity foreign = chestRepository.save(chest("cohort-b"));
        entityManager.flush();
        entityManager.clear();

        assertThat(chestRepository.findForUpdate(ORG_A, visible.getId(), "cohort-a")).isPresent();
        assertThat(entityManager.getLockMode(chestRepository.findForUpdate(ORG_A, visible.getId(), "cohort-a").orElseThrow()))
                .isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        assertThat(chestRepository.findForUpdate(ORG_A, deleted.getId(), "cohort-a")).isEmpty();
        assertThat(chestRepository.findForUpdate(ORG_A, foreign.getId(), "cohort-a")).isEmpty();
    }
}
