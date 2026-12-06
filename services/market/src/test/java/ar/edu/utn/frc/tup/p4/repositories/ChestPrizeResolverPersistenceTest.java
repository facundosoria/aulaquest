package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BoostMode;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRarity;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ConsumptionRule;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeResolver;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The prizes built by {@link ChestPrizeResolver} are saved as they come, with the real
 * repositories; shared by H2 and the PostgreSQL subclass (US #12002 T04, Task #12008).
 */
@DataJpaTest
@Import({ChestPrizeResolver.class, ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy.class,
        ar.edu.utn.frc.tup.p4.services.impl.ChestCoinPrizePolicy.class,
        ar.edu.utn.frc.tup.p4.services.impl.ChestXpPrizePolicy.class})
// The TTL boost prize below is copied with the flag on; with it off the resolver rejects it (US-12004 T04).
@org.springframework.test.context.TestPropertySource(properties = "market.offers.ttl-boost.enabled=true")
@DisplayName("ChestPrizeResolver output persisted with the real repositories")
public class ChestPrizeResolverPersistenceTest {

    private static final String COURSE = "cohort-a";

    private static final UUID ORG = TestOrganizations.ORG_A;

    @Autowired
    private ChestPrizeResolver resolver;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private ChestRepository chestRepository;

    @Autowired
    private ChestRewardRepository rewardRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void resolvedPrizes_should_beSavedAsTheyCome_withoutTouchingStock() {
        CourseCatalogOfferEntity shield = offerRepository.save(offer("shield", ItemType.SHIELD, 80).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).totalStock(5).availableStock(0).unitsSold(5).build());
        CourseCatalogOfferEntity ttl = offerRepository.save(offer("ttl", ItemType.BOOST_XP, 120)
                .multiplier(new BigDecimal("1.50")).boostMode(BoostMode.TTL).durationMinutes(60).build());
        CourseCatalogOfferEntity exam = offerRepository.save(offer("exam", ItemType.BOOST_COINS, 90)
                .multiplier(new BigDecimal("2.00")).boostMode(BoostMode.PER_EXAM).attempts(2)
                .consumptionRule(ConsumptionRule.ALWAYS_CONSUME).build());
        CourseCatalogOfferEntity life = offerRepository.save(offer("life", ItemType.LIFE, 150).livesGranted(2).build());
        entityManager.flush();
        entityManager.clear();

        List<ChestRewardEntity> prizes = resolver.resolve(ORG, COURSE, List.of(
                prize(shield.getId(), ChestRarity.RARE), prize(ttl.getId(), null),
                prize(exam.getId(), ChestRarity.EPIC), prize(life.getId(), ChestRarity.LEGENDARY))).prizes();
        Long chestId = chestRepository.save(ChestEntity.builder().organizationId(ORG).courseId(COURSE).createdBy("professor-a")
                .name("Cofre").coinPrice(100).build()).getId();
        for (ChestRewardEntity prize : prizes) {
            prize.setChestId(chestId);
            if (prize.getRarity() == null) {
                prize.setRarity(ChestRarity.COMMON);
            }
        }
        rewardRepository.saveAllAndFlush(prizes);
        entityManager.clear();

        List<ChestRewardEntity> loaded = rewardRepository
                .findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG, chestId);
        assertThat(loaded).extracting(r -> r.getItemSnapshot().getItemType())
                .containsExactly(ItemType.SHIELD, ItemType.BOOST_XP, ItemType.BOOST_COINS, ItemType.LIFE);
        assertThat(loaded).extracting(ChestRewardEntity::getItemValue).containsExactly(80, 120, 90, 150);
        assertThat(loaded).extracting(ChestRewardEntity::getSourceOfferId)
                .containsExactly(shield.getId(), ttl.getId(), exam.getId(), life.getId());
        assertThat(loaded.get(0).getItemSnapshot().getCharges()).isEqualTo(3);
        assertThat(loaded.get(1).getItemSnapshot().getDurationMinutes()).isEqualTo(60);
        assertThat(loaded.get(2).getItemSnapshot().getAttempts()).isEqualTo(2);
        assertThat(loaded.get(3).getItemSnapshot().getLivesGranted()).isEqualTo(2);
        CourseCatalogOfferEntity reloaded = offerRepository.findById(shield.getId()).orElseThrow();
        assertThat(reloaded.getTotalStock()).isEqualTo(5);
        assertThat(reloaded.getAvailableStock()).isZero();
        assertThat(reloaded.getUnitsSold()).isEqualTo(5);
    }

    private static ChestPrizeRequestDto prize(Long offerId, ChestRarity rarity) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, rarity);
    }

    private static CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder offer(String template, ItemType type,
                                                                                int price) {
        return CourseCatalogOfferEntity.builder().organizationId(ORG).courseId(COURSE).templateId("tpl-" + template).itemType(type)
                .customName("Oferta " + template).coinPrice(price).active(true).deleted(false);
    }
}
