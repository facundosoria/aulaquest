package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Repository slice tests for storefront publication filtering.
 */
@DataJpaTest
class CourseCatalogOfferRepositoryTest {

    private static final String COURSE_ID = "COURSE_OFFER_REPO_TEST";
    private static final String OTHER_COURSE_ID = "COURSE_OFFER_REPO_TEST_OTHER";
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 9, 22, 12, 0);

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Test
    @DisplayName("La consulta de vitrina excluye vencidas y conserva publicaciones sin TTL")
    void findPublishedShouldApplyExpiryInDatabase() {
        CourseCatalogOfferEntity unlimited = offerRepository.save(offer("without-ttl", ItemType.SHIELD, null));
        offerRepository.save(offer("expired", ItemType.SHIELD, NOW));
        CourseCatalogOfferEntity future = offerRepository.save(
                offer("future", ItemType.BOOST_XP, NOW.plusSeconds(1))
        );

        assertThat(offerRepository.findPublishedByCourseId(TestOrganizations.ORG_A, COURSE_ID, NOW))
                .extracting(CourseCatalogOfferEntity::getId)
                .containsExactlyInAnyOrder(unlimited.getId(), future.getId());
    }

    @Test
    @DisplayName("La consulta de vitrina combina tipo de item y vigencia")
    void findPublishedByItemTypeShouldApplyBothFilters() {
        CourseCatalogOfferEntity shield = offerRepository.save(
                offer("shield", ItemType.SHIELD, NOW.plusMinutes(1))
        );
        offerRepository.save(offer("expired-shield", ItemType.SHIELD, NOW.minusNanos(1)));
        offerRepository.save(offer("boost", ItemType.BOOST_XP, NOW.plusMinutes(1)));

        assertThat(offerRepository.findPublishedByCourseIdAndItemType(TestOrganizations.ORG_A, COURSE_ID, ItemType.SHIELD, NOW))
                .extracting(CourseCatalogOfferEntity::getId)
                .containsExactly(shield.getId());
    }

    @Test
    @DisplayName("Management includes expired, inactive and legacy-deleted offers")
    void findForManagementShouldIncludeExpiredAndInactiveOffers() {
        CourseCatalogOfferEntity activeExpired = offerRepository.save(offer("expired-active", ItemType.SHIELD, NOW.minusMinutes(5)));
        CourseCatalogOfferEntity activeUnlimited = offerRepository.save(offer("unlimited-active", ItemType.SHIELD, null));

        CourseCatalogOfferEntity inactiveExpired = offer("expired-inactive", ItemType.SHIELD, NOW.minusMinutes(10));
        inactiveExpired.setActive(false);
        inactiveExpired = offerRepository.save(inactiveExpired);

        CourseCatalogOfferEntity deletedOffer = offer("deleted-offer", ItemType.SHIELD, null);
        deletedOffer.setDeleted(true);
        offerRepository.save(deletedOffer);

        assertThat(offerRepository.findForManagementByCourseId(TestOrganizations.ORG_A, COURSE_ID))
                .extracting(CourseCatalogOfferEntity::getId)
                .containsExactly(activeExpired.getId(), activeUnlimited.getId(), inactiveExpired.getId(), deletedOffer.getId());
    }

    @Test
    @DisplayName("Summary counts legacy-deleted offers as inactive and preserves their latest update")
    void summarizeByCourseIdsShouldAggregatePerCourseInOneQuery() {
        for (CourseCatalogOfferEntity published : List.of(
                offer("published-unlimited", ItemType.SHIELD, null),
                offer("published-future", ItemType.BOOST_XP, NOW.plusMinutes(1)),
                offer("expired", ItemType.SHIELD, NOW.minusMinutes(1)))) {
            published.setUpdatedAt(NOW);
            offerRepository.save(published);
        }

        CourseCatalogOfferEntity paused = offer("paused", ItemType.LIFE, null);
        paused.setActive(false);
        paused.setUpdatedAt(NOW.plusHours(1));
        offerRepository.save(paused);

        CourseCatalogOfferEntity deleted = offer("deleted", ItemType.SHIELD, null);
        deleted.setDeleted(true);
        deleted.setUpdatedAt(NOW.plusDays(1));
        offerRepository.save(deleted);

        CourseCatalogOfferEntity otherCourse = offer("other-course", ItemType.SHIELD, null);
        otherCourse.setCourseId(OTHER_COURSE_ID);
        offerRepository.save(otherCourse);

        List<CourseCatalogSummaryView> rows = offerRepository.summarizeByCourseIds(TestOrganizations.ORG_A, 
                List.of(COURSE_ID, OTHER_COURSE_ID, "COURSE_WITHOUT_OFFERS"), NOW);

        assertThat(rows).extracting(CourseCatalogSummaryView::getCourseId)
                .containsExactlyInAnyOrder(COURSE_ID, OTHER_COURSE_ID);
        CourseCatalogSummaryView summary = rows.stream()
                .filter(row -> COURSE_ID.equals(row.getCourseId()))
                .findFirst()
                .orElseThrow();
        assertThat(summary.getActiveOffers()).isEqualTo(2L);
        assertThat(summary.getInactiveOffers()).isEqualTo(3L);
        assertThat(summary.getLastUpdatedAt()).isEqualTo(NOW.plusDays(1));
    }

    @Test
    @DisplayName("findByOrganizationIdAndIdInAndCourseId trae inactivas, vencidas y borradas del curso, "
            + "y nunca de otro curso ni de otra organizacion")
    void findByIdInAndCourseIdShouldIncludeLegacyRows_andExcludeOtherCoursesAndOrganizations() {
        CourseCatalogOfferEntity active = offerRepository.save(offer("in-active", ItemType.SHIELD, null));
        CourseCatalogOfferEntity inactive = offer("in-inactive", ItemType.LIFE, null);
        inactive.setActive(false);
        inactive = offerRepository.save(inactive);
        CourseCatalogOfferEntity expired = offerRepository.save(offer("in-expired", ItemType.SHIELD, NOW.minusDays(1)));
        CourseCatalogOfferEntity deleted = offer("in-deleted", ItemType.SHIELD, null);
        deleted.setDeleted(true);
        deleted = offerRepository.save(deleted);
        CourseCatalogOfferEntity foreign = offer("in-foreign", ItemType.SHIELD, null);
        foreign.setCourseId(OTHER_COURSE_ID);
        foreign = offerRepository.save(foreign);
        CourseCatalogOfferEntity otherOrganization = offer("in-other-organization", ItemType.SHIELD, null);
        otherOrganization.setOrganizationId(TestOrganizations.ORG_B);
        otherOrganization = offerRepository.save(otherOrganization);
        CourseCatalogOfferEntity notRequested = offerRepository.save(offer("in-not-requested", ItemType.SHIELD, null));

        assertThat(offerRepository.findByOrganizationIdAndIdInAndCourseId(TestOrganizations.ORG_A,
                List.of(active.getId(), inactive.getId(), expired.getId(), deleted.getId(), foreign.getId(),
                        otherOrganization.getId(), -1L),
                COURSE_ID))
                .extracting(CourseCatalogOfferEntity::getId)
                .containsExactlyInAnyOrder(active.getId(), inactive.getId(), expired.getId(), deleted.getId())
                .doesNotContain(notRequested.getId());
    }

    private static CourseCatalogOfferEntity offer(
            String templateId,
            ItemType itemType,
            LocalDateTime publicationExpiresAt
    ) {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId(templateId)
                .itemType(itemType)
                .customName(templateId)
                .coinPrice(100)
                .active(true)
                .deleted(false)
                .publicationExpiresAt(publicationExpiresAt)
                .build();
    }
}
