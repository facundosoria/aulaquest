package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for US-1052 T03 on the {@code mock} transport and the
 * real database: only the move from paused to active writes a notice.
 * Setting the same state again, pausing or editing an active offer leaves the
 * outbox as the publication left it. Each test uses its own course id, so
 * rows written by other tests on the shared in-memory database do not
 * interfere.
 */
@SpringBootTest
@DisplayName("US-1052 T03: offer notices are written only when an offer goes from paused to active")
class CatalogOfferNoticeTransitionIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Professor assigned to every course by {@code CourseCohortClientStub}.
     */
    private static final String PROFESSOR_ID = "201";

    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);

    private static final String PUBLISHED = "CATALOG_OFFER_PUBLISHED";

    private static final String REACTIVATED = "CATALOG_OFFER_REACTIVATED";

    @Autowired
    private CourseCatalogManageService catalogManageService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    private static CatalogOfferPublishDto shieldRequest() {
        return CatalogOfferPublishDto.builder()
                .templateId("tpl-shield-base")
                .itemType(ItemType.SHIELD)
                .customName("Escudo anti-error")
                .coinPrice(120)
                .configuration(OfferConfigurationRequestDto.builder()
                        .charges(1)
                        .applicableChallenges(ChallengeApplicability.ALL)
                        .build())
                .build();
    }

    private Long publish(String courseId) {
        return catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, shieldRequest(), PROFESSOR_ID, PROFESSOR_ROLES).getId();
    }

    private void setActive(String courseId, Long offerId, boolean active) {
        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId,
                CatalogOfferUpdateDto.builder().active(active).build(), PROFESSOR_ID, PROFESSOR_ROLES);
    }

    private List<String> noticeTypesOf(String courseId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_OFFER.equals(row.getAggregateType()))
                .filter(row -> courseId.equals(row.getMessageKey()))
                .map(OutboxEventEntity::getEventType)
                .toList();
    }

    @Test
    @DisplayName("activating an already active offer through the course route writes nothing")
    void sameStateOnCourseRoute_shouldWriteNoNotice() {
        String courseId = "COURSE_US1052_T03_SAME_COURSE";
        Long offerId = publish(courseId);

        setActive(courseId, offerId, true);

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("pausing an offer writes nothing")
    void pause_shouldWriteNoNotice() {
        String courseId = "COURSE_US1052_T03_PAUSE";
        Long offerId = publish(courseId);

        setActive(courseId, offerId, false);

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("editing the text and price of an active offer writes nothing")
    void editActiveOffer_shouldWriteNoNotice() {
        String courseId = "COURSE_US1052_T03_EDIT";
        Long offerId = publish(courseId);
        CatalogOfferUpdateDto edit = CatalogOfferUpdateDto.builder()
                .customName("Escudo anti-error mejorado")
                .coinPrice(150)
                .build();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId, edit, PROFESSOR_ID, PROFESSOR_ROLES);

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("pausing and then reactivating an offer writes exactly one reactivation notice keyed by the course")
    void pauseThenReactivate_shouldWriteOneReactivatedNotice() {
        String courseId = "COURSE_US1052_T03_REACTIVATE";
        Long offerId = publish(courseId);

        setActive(courseId, offerId, false);
        setActive(courseId, offerId, true);

        assertThat(noticeTypesOf(courseId)).containsExactlyInAnyOrder(PUBLISHED, REACTIVATED);
    }
}
