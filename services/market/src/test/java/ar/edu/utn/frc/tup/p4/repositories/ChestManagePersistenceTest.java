package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestVersionConflictException;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.ChestEvaluator;
import ar.edu.utn.frc.tup.p4.services.impl.ChestManageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeMerger;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeResolver;
import ar.edu.utn.frc.tup.p4.services.impl.ChestRules;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The chest manage service with the real repositories and chest components:
 * version increments when only the prizes change, removed prizes stay as
 * deleted rows and offer stock never changes. Shared by H2 and the PostgreSQL
 * subclass (US #12002 T05, Task #12009).
 */
@DataJpaTest
@Import({ChestManageServiceImpl.class, ChestRules.class, ChestEvaluator.class, ChestPrizeResolver.class,
        ChestPrizeMerger.class, ChestMapper.class, ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy.class,
        ar.edu.utn.frc.tup.p4.services.impl.ChestCoinPrizePolicy.class,
        ar.edu.utn.frc.tup.p4.services.impl.ChestXpPrizePolicy.class})
@DisplayName("ChestManageServiceImpl with the real repositories")
public class ChestManagePersistenceTest {

    private static final String COURSE = "cohort-a";
    private static final String PROFESSOR = "professor-a";

    @MockitoBean
    private ResourceChangedPublisher resourceChangedPublisher;

    @Autowired
    private ChestManageServiceImpl service;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private ChestRepository chestRepository;

    @Autowired
    private ChestRewardRepository rewardRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void editingOnlyPrizes_should_incrementTheVersion_keepRemovedRows_andNeverTouchStock() {
        CourseCatalogOfferEntity shield = offerRepository.save(offer("shield", ItemType.SHIELD, 40).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).totalStock(5).availableStock(5).unitsSold(0).build());
        CourseCatalogOfferEntity life = offerRepository.save(offer("life", ItemType.LIFE, 100).livesGranted(1)
                .totalStock(2).availableStock(2).unitsSold(0).build());
        newRequest();

        ChestResponseDto created = service.create(ORG_A, COURSE, PROFESSOR,
                request(List.of(prize(shield.getId()), prize(life.getId())), null));
        newRequest();
        assertThat(created.version()).isZero();
        Long removedId = created.prizes().get(1).prizeId();

        ChestResponseDto edited = service.update(ORG_A, COURSE, created.chestId(),
                request(List.of(prize(shield.getId())), 0L));
        newRequest();

        assertThat(edited.version()).isEqualTo(1L);
        assertThat(chestRepository.findById(created.chestId()).orElseThrow().getVersion()).isEqualTo(1L);
        assertThat(edited.prizes()).extracting(ChestPrizeResponseDto::prizeId)
                .containsExactly(created.prizes().get(0).prizeId());
        ChestRewardEntity removed = rewardRepository.findById(removedId).orElseThrow();
        assertThat(removed.getDeleted()).isTrue();
        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG_A, created.chestId()))
                .hasSize(1);
        assertThat(offerRepository.findById(shield.getId()).orElseThrow().getAvailableStock()).isEqualTo(5);
        assertThat(offerRepository.findById(life.getId()).orElseThrow().getAvailableStock()).isEqualTo(2);

        assertThatThrownBy(() -> service.update(ORG_A, COURSE, created.chestId(),
                request(List.of(prize(shield.getId())), 0L)))
                .isInstanceOf(ChestVersionConflictException.class);
    }

    @Test
    void lifecycle_should_persistEveryStatus_andDiscardedDraftIsNotFound() {
        CourseCatalogOfferEntity shield = offerRepository.save(offer("shield", ItemType.SHIELD, 40).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).build());
        newRequest();
        Long chestId = service.create(ORG_A, COURSE, PROFESSOR, request(List.of(prize(shield.getId())), null)).chestId();
        newRequest();

        service.publish(ORG_A, COURSE, chestId);
        newRequest();
        assertThat(status(chestId)).isEqualTo(ChestStatus.PUBLISHED);
        service.deactivate(ORG_A, COURSE, chestId);
        newRequest();
        assertThat(status(chestId)).isEqualTo(ChestStatus.DEACTIVATED);
        ChestResponseDto reactivated = service.publish(ORG_A, COURSE, chestId);
        newRequest();
        assertThat(reactivated.version()).isEqualTo(3L);

        Long draftId = service.create(ORG_A, COURSE, PROFESSOR, request(List.of(prize(shield.getId())), null)).chestId();
        newRequest();
        service.discard(ORG_A, COURSE, draftId);
        newRequest();
        ChestEntity discarded = chestRepository.findById(draftId).orElseThrow();
        assertThat(discarded.getDeleted()).isTrue();
        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(ORG_A, draftId)).isEmpty();
        assertThatThrownBy(() -> service.publish(ORG_A, COURSE, draftId))
                .isInstanceOf(ChestNotFoundException.class);
    }

    private ChestStatus status(Long chestId) {
        return chestRepository.findById(chestId).orElseThrow().getStatus();
    }

    private void newRequest() {
        entityManager.flush();
        entityManager.clear();
    }

    private static ChestRequestDto request(List<ChestPrizeRequestDto> prizes, Long version) {
        return ChestRequestDto.builder().name("Cofre").coinPrice(100).prizes(prizes).version(version).build();
    }

    private static ChestPrizeRequestDto prize(Long offerId) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, null);
    }

    private static CourseCatalogOfferEntity.CourseCatalogOfferEntityBuilder offer(String template, ItemType type,
                                                                                int price) {
        return CourseCatalogOfferEntity.builder().organizationId(ORG_A).courseId(COURSE).templateId("tpl-" + template).itemType(type)
                .customName("Oferta " + template).coinPrice(price).active(true).deleted(false);
    }
}
