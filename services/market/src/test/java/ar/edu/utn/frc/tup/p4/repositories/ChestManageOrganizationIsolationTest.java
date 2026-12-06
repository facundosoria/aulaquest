package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.clients.ResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestResponseDto;
import ar.edu.utn.frc.tup.p4.entities.ChestEntity;
import ar.edu.utn.frc.tup.p4.entities.ChestRewardEntity;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestNotFoundException;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ChestStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestEvaluator;
import ar.edu.utn.frc.tup.p4.services.impl.ChestManageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeMerger;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeResolver;
import ar.edu.utn.frc.tup.p4.services.impl.ChestRules;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * Organization isolation of the chest management service with the real
 * repositories, in both directions (owner A with caller B, and owner B with
 * caller A), on the same course id: a chest of another organization behaves
 * like a missing one for every operation, writes nothing, and the offers of
 * another organization cannot be copied as prizes. Shared by H2 and the
 * PostgreSQL subclass (identity adoption, step 2: develop PR #270).
 */
@DataJpaTest
@Import({ChestManageServiceImpl.class, ChestRules.class, ChestEvaluator.class, ChestPrizeResolver.class,
        ChestPrizeMerger.class, ChestMapper.class, ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy.class,
        ar.edu.utn.frc.tup.p4.services.impl.ChestCoinPrizePolicy.class,
        ar.edu.utn.frc.tup.p4.services.impl.ChestXpPrizePolicy.class})
@DisplayName("ChestManageServiceImpl isolates the chests of each organization")
public class ChestManageOrganizationIsolationTest {

    private static final String COURSE = "cohort-a";
    private static final String PROFESSOR = TestUsers.id("professor-a");
    private static final long MISSING_ID = 987_654L;

    @MockitoBean
    private CourseMarketAvailabilityService marketAvailability;

    @MockitoBean
    private CourseMembershipService memberships;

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

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("update of a chest of another organization is the not-found of a missing one and writes nothing")
    void update_should_behaveAsMissing_forAChestOfAnotherOrganization(UUID owner, UUID foreign) {
        Long offerId = offer(owner, "shield", 40);
        Long chestId = draft(owner, offerId);

        Throwable foreignError = catchThrowable(() -> service.update(foreign, COURSE, chestId,
                request("Hijacked", List.of(prize(offerId)), 0L)));
        Throwable missingError = catchThrowable(() -> service.update(foreign, COURSE, MISSING_ID,
                request("Hijacked", List.of(prize(offerId)), 0L)));

        assertNotFound(foreignError, chestId);
        assertNotFound(missingError, MISSING_ID);
        ChestEntity stored = stored(chestId);
        assertThat(stored.getName()).isEqualTo("Cofre");
        assertThat(stored.getVersion()).isZero();
        assertThat(prizes(owner, chestId)).hasSize(1);
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("publish of a chest of another organization is the not-found of a missing one and writes nothing")
    void publish_should_behaveAsMissing_forAChestOfAnotherOrganization(UUID owner, UUID foreign) {
        Long chestId = draft(owner, offer(owner, "shield", 40));

        Throwable foreignError = catchThrowable(() -> service.publish(foreign, COURSE, chestId));
        Throwable missingError = catchThrowable(() -> service.publish(foreign, COURSE, MISSING_ID));

        assertNotFound(foreignError, chestId);
        assertNotFound(missingError, MISSING_ID);
        assertThat(stored(chestId).getStatus()).isEqualTo(ChestStatus.DRAFT);
        assertThat(stored(chestId).getVersion()).isZero();
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("deactivate of a chest of another organization is the not-found of a missing one and writes nothing")
    void deactivate_should_behaveAsMissing_forAChestOfAnotherOrganization(UUID owner, UUID foreign) {
        Long chestId = draft(owner, offer(owner, "shield", 40));
        service.publish(owner, COURSE, chestId);
        newRequest();

        Throwable foreignError = catchThrowable(() -> service.deactivate(foreign, COURSE, chestId));
        Throwable missingError = catchThrowable(() -> service.deactivate(foreign, COURSE, MISSING_ID));

        assertNotFound(foreignError, chestId);
        assertNotFound(missingError, MISSING_ID);
        assertThat(stored(chestId).getStatus()).isEqualTo(ChestStatus.PUBLISHED);
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("discard of a chest of another organization is the not-found of a missing one and deletes nothing")
    void discard_should_behaveAsMissing_forAChestOfAnotherOrganization(UUID owner, UUID foreign) {
        Long chestId = draft(owner, offer(owner, "shield", 40));

        Throwable foreignError = catchThrowable(() -> service.discard(foreign, COURSE, chestId));
        Throwable missingError = catchThrowable(() -> service.discard(foreign, COURSE, MISSING_ID));

        assertNotFound(foreignError, chestId);
        assertNotFound(missingError, MISSING_ID);
        assertThat(stored(chestId).getDeleted()).isFalse();
        assertThat(prizes(owner, chestId)).hasSize(1);
        service.discard(owner, COURSE, chestId);
        newRequest();
        assertThat(stored(chestId).getDeleted()).isTrue();
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("the chests and prizes of one organization are not read by another one")
    void reads_should_notSeeTheChestsOfAnotherOrganization(UUID owner, UUID foreign) {
        Long chestId = draft(owner, offer(owner, "shield", 40));

        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(foreign, chestId, COURSE))
                .isEmpty();
        assertThat(chestRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(foreign, COURSE)).isEmpty();
        assertThat(rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(
                foreign, chestId)).isEmpty();
        assertThat(chestRepository.findByOrganizationIdAndIdAndCourseIdAndDeletedFalse(owner, chestId, COURSE))
                .isPresent();
        assertThat(prizes(owner, chestId)).hasSize(1);
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("create cannot use as a prize an offer of another organization, as if the offer were missing")
    void create_should_rejectAnOfferOfAnotherOrganization(UUID owner, UUID foreign) {
        Long ownerOffer = offer(owner, "shield", 40);

        Throwable foreignOffer = catchThrowable(() -> service.create(foreign, COURSE, PROFESSOR,
                request("Cofre", List.of(prize(ownerOffer)), null)));
        Throwable missingOffer = catchThrowable(() -> service.create(foreign, COURSE, PROFESSOR,
                request("Cofre", List.of(prize(MISSING_ID)), null)));

        assertOfferNotFound(foreignOffer);
        assertOfferNotFound(missingOffer);
        assertThat(chestRepository.findAll()).isEmpty();
        assertThat(rewardRepository.findAll()).isEmpty();
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("editing a draft cannot add an offer of another organization and keeps the chest as it was")
    void update_should_rejectAnOfferOfAnotherOrganization(UUID owner, UUID foreign) {
        Long ownerOffer = offer(owner, "shield", 40);
        Long foreignOffer = offer(foreign, "life", 100);
        Long foreignChest = draft(foreign, foreignOffer);

        Throwable error = catchThrowable(() -> service.update(foreign, COURSE, foreignChest,
                request("Cofre", List.of(prize(foreignOffer), prize(ownerOffer)), 0L)));

        assertOfferNotFound(error, "prizes[1].source_offer_id");
        // A rejected request rolls back in production; the test shares one transaction, so drop what it left managed.
        entityManager.clear();
        assertThat(stored(foreignChest).getVersion()).isZero();
        assertThat(prizes(foreign, foreignChest)).extracting(ChestRewardEntity::getSourceOfferId)
                .containsExactly(foreignOffer);
    }

    @ParameterizedTest(name = "owner {0}, caller {1}")
    @MethodSource("ar.edu.utn.frc.tup.p4.support.TestOrganizations#directions")
    @DisplayName("the same course id in two organizations keeps independent chests, offers and prize copies")
    void sameCourseId_should_keepChestsAndPrizeCopiesIndependent(UUID owner, UUID other) {
        Long ownerOffer = offer(owner, "shield", 40);
        Long otherOffer = offer(other, "shield", 90);

        ChestResponseDto ownerChest = service.create(owner, COURSE, PROFESSOR,
                request("Cofre", List.of(prize(ownerOffer)), null));
        ChestResponseDto otherChest = service.create(other, COURSE, PROFESSOR,
                request("Cofre", List.of(prize(otherOffer)), null));
        newRequest();

        assertThat(ownerChest.chestId()).isNotEqualTo(otherChest.chestId());
        assertThat(ownerChest.prizes().get(0).itemValue()).isEqualTo(40);
        assertThat(otherChest.prizes().get(0).itemValue()).isEqualTo(90);
        assertThat(chestRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(owner, COURSE))
                .extracting(ChestEntity::getId).containsExactly(ownerChest.chestId());
        assertThat(chestRepository.findByOrganizationIdAndCourseIdAndDeletedFalse(other, COURSE))
                .extracting(ChestEntity::getId).containsExactly(otherChest.chestId());
        assertThat(stored(ownerChest.chestId()).getOrganizationId()).isEqualTo(owner);
        assertThat(prizes(owner, ownerChest.chestId())).allMatch(prize -> owner.equals(prize.getOrganizationId()));

        service.publish(owner, COURSE, ownerChest.chestId());
        newRequest();
        assertThat(stored(ownerChest.chestId()).getStatus()).isEqualTo(ChestStatus.PUBLISHED);
        assertThat(stored(otherChest.chestId()).getStatus()).isEqualTo(ChestStatus.DRAFT);

        service.discard(other, COURSE, otherChest.chestId());
        newRequest();
        assertThat(stored(otherChest.chestId()).getDeleted()).isTrue();
        assertThat(stored(ownerChest.chestId()).getDeleted()).isFalse();
        assertThat(prizes(owner, ownerChest.chestId())).hasSize(1);
    }

    @Test
    @DisplayName("a chest of one organization is not found by the other one with its own course id either")
    void bothOrganizations_should_notReachEachOthersChestById() {
        UUID a = TestOrganizations.ORG_A;
        UUID b = TestOrganizations.ORG_B;
        Long chestA = draft(a, offer(a, "shield", 40));
        Long chestB = draft(b, offer(b, "shield", 90));

        assertNotFound(catchThrowable(() -> service.publish(a, COURSE, chestB)), chestB);
        assertNotFound(catchThrowable(() -> service.publish(b, COURSE, chestA)), chestA);
        assertThat(stored(chestA).getStatus()).isEqualTo(ChestStatus.DRAFT);
        assertThat(stored(chestB).getStatus()).isEqualTo(ChestStatus.DRAFT);
    }

    private Long offer(UUID organization, String template, int price) {
        CourseCatalogOfferEntity saved = offerRepository.save(CourseCatalogOfferEntity.builder()
                .organizationId(organization).courseId(COURSE).templateId("tpl-" + template).itemType(ItemType.SHIELD)
                .charges(3).applicableChallenges(ChallengeApplicability.ALL).customName("Oferta " + template)
                .coinPrice(price).active(true).deleted(false).build());
        newRequest();
        return saved.getId();
    }

    private Long draft(UUID organization, Long offerId) {
        Long chestId = service.create(organization, COURSE, PROFESSOR,
                request("Cofre", List.of(prize(offerId)), null)).chestId();
        newRequest();
        return chestId;
    }

    private ChestEntity stored(Long chestId) {
        return chestRepository.findById(chestId).orElseThrow();
    }

    private List<ChestRewardEntity> prizes(UUID organization, Long chestId) {
        return rewardRepository.findByOrganizationIdAndChestIdAndDeletedFalseOrderByPositionAscIdAsc(organization,
                chestId);
    }

    private void newRequest() {
        entityManager.flush();
        entityManager.clear();
    }

    private static void assertNotFound(Throwable error, Long chestId) {
        ChestNotFoundException expected = new ChestNotFoundException(chestId, COURSE);
        assertThat(error).isInstanceOf(ChestNotFoundException.class);
        ChestNotFoundException actual = (ChestNotFoundException) error;
        assertThat(actual.getStatus()).isEqualTo(expected.getStatus());
        assertThat(actual.getCode()).isEqualTo(expected.getCode());
        assertThat(actual.getParams()).isEqualTo(expected.getParams());
        assertThat(actual.getMessage()).isEqualTo(expected.getMessage());
    }

    private static void assertOfferNotFound(Throwable error) {
        assertOfferNotFound(error, "prizes[0].source_offer_id");
    }

    private static void assertOfferNotFound(Throwable error, String field) {
        assertThat(error).isInstanceOf(ChestInvalidParametersException.class);
        assertThat(((ChestInvalidParametersException) error).getErrors()).singleElement().satisfies(fieldError -> {
            assertThat(fieldError.getField()).isEqualTo(field);
            assertThat(fieldError.getMessage()).isEqualTo(ChestPrizeResolver.MSG_OFFER_NOT_FOUND);
        });
    }

    private static ChestRequestDto request(String name, List<ChestPrizeRequestDto> prizes, Long version) {
        return ChestRequestDto.builder().name(name).coinPrice(100).prizes(prizes).version(version).build();
    }

    private static ChestPrizeRequestDto prize(Long offerId) {
        return new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, null);
    }
}
