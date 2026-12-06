package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferUpdateDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.OfferUpdateNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.support.TestUsers;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.when;

/**
 * Integration test for US-1052 T04 on the {@code mock} transport and the
 * real database: the notice scenarios of the contract across actors, routes,
 * stock changes and expired offers. Only a professor creating an offer, or
 * moving a paused one to active while it has not expired, writes a notice;
 * ADMIN, GESTOR and MS never do, by any route. The clock is mocked so expiry
 * and {@code publishedAt} are deterministic. Each test uses its own course
 * id, so rows written by other tests on the shared in-memory database do not
 * interfere.
 */
@SpringBootTest
@DisplayName("US-1052 T04: offer notice scenarios across actors, stock changes and expired offers")
class CatalogOfferNoticeScenariosIntegrationTest {

    @MockitoBean
    private CourseCohortClient courseCohortClient;

    @BeforeEach
    void stubCourseCohortClient() {
        CourseCohortClientStub.install(courseCohortClient);
    }


    /**
     * Professor assigned to every course by {@code CourseCohortClientStub},
     * also used as the user id of the administrative actors.
     */
    private static final String USER_ID = "201";

    /**
     * GESTOR of every course in {@code CourseCohortClientStub}: since DEC-037 a GESTOR writes the
     * catalog only on a cohort where Cursos lists it as GESTOR, so it cannot reuse the professor id.
     */
    private static final String GESTOR_ID = TestUsers.id("gestor-1");

    private static final Set<UserRole> PROFESSOR_ROLES = Set.of(UserRole.PROFESSOR);

    private static final Set<UserRole> ADMIN_AND_PROFESSOR = Set.of(UserRole.ADMIN, UserRole.PROFESSOR);

    private static final String PUBLISHED = "CATALOG_OFFER_PUBLISHED";

    private static final String REACTIVATED = "CATALOG_OFFER_REACTIVATED";

    private static final Instant BASE_INSTANT = Instant.parse("2026-10-01T10:00:00Z");

    private static final int PUBLICATION_TTL_MINUTES = 60;

    private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(5);

    @Autowired
    private CourseCatalogManageService catalogManageService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @MockitoBean
    private Clock clock;

    @BeforeEach
    void setUp() {
        setClock(BASE_INSTANT);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    private void setClock(Instant instant) {
        when(clock.instant()).thenReturn(instant);
    }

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

    private static String actorOf(UserRole role) {
        return role == UserRole.GESTOR ? GESTOR_ID : USER_ID;
    }

    private Long publish(String courseId) {
        return catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, shieldRequest(), USER_ID, PROFESSOR_ROLES).getId();
    }

    private void pause(String courseId, Long offerId) {
        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId,
                CatalogOfferUpdateDto.builder().active(false).build(), USER_ID, PROFESSOR_ROLES);
    }

    private Long publishAndPause(String courseId) {
        Long offerId = publish(courseId);
        pause(courseId, offerId);
        return offerId;
    }

    /**
     * Publishes an offer with a 60-minute publication duration, moves the
     * clock past its expiry and pauses it. A paused offer freezes its
     * duration (Task #9331), so it must expire while active.
     */
    private Long publishPauseAndExpire(String courseId) {
        CatalogOfferPublishDto request = shieldRequest();
        request.setPublicationDurationMinutes(PUBLICATION_TTL_MINUTES);
        Long offerId = catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, request, USER_ID, PROFESSOR_ROLES).getId();
        setClock(BASE_INSTANT.plus(Duration.ofMinutes(PUBLICATION_TTL_MINUTES + 1L)));
        pause(courseId, offerId);
        return offerId;
    }

    private static CatalogOfferUpdateDto reactivation() {
        return CatalogOfferUpdateDto.builder().active(true).build();
    }

    private List<OutboxEventEntity> noticeRowsOf(String courseId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_OFFER.equals(row.getAggregateType()))
                .filter(row -> courseId.equals(row.getMessageKey()))
                .toList();
    }

    private List<String> noticeTypesOf(String courseId) {
        return noticeRowsOf(courseId).stream()
                .map(OutboxEventEntity::getEventType)
                .toList();
    }

    private OutboxEventEntity reactivatedRowOf(String courseId) {
        List<OutboxEventEntity> rows = noticeRowsOf(courseId).stream()
                .filter(row -> REACTIVATED.equals(row.getEventType()))
                .toList();
        assertThat(rows).hasSize(1);
        return rows.get(0);
    }

    // ---- Contract payload and mock delivery ----

    @Test
    @DisplayName("a professor reactivating an edited offer through updateOffer writes CATALOG_OFFER_REACTIVATED"
            + " with the contract payload as the offer now stands")
    void reactivationThroughUpdateOffer_shouldWriteContractPayload() throws Exception {
        String courseId = "COURSE_US1052_T04_PAYLOAD";
        Long offerId = publishAndPause(courseId);
        Instant reactivatedAt = BASE_INSTANT.plus(Duration.ofMinutes(30));
        setClock(reactivatedAt);
        CatalogOfferUpdateDto edit = CatalogOfferUpdateDto.builder()
                .customName("Escudo reforzado")
                .coinPrice(150)
                .totalStock(8)
                .active(true)
                .build();

        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId, edit, USER_ID, PROFESSOR_ROLES);

        assertThat(noticeTypesOf(courseId)).containsExactlyInAnyOrder(PUBLISHED, REACTIVATED);
        OutboxEventEntity row = reactivatedRowOf(courseId);
        assertThat(row.getAggregateId()).isEqualTo(offerId);
        assertThat(row.getTopic()).isEqualTo("market.events");

        JsonNode envelope = new ObjectMapper().readTree(row.getPayload());
        assertThat(envelope.get("event_id").asText()).isEqualTo(row.getId().toString());
        assertThat(envelope.get("event_type").asText()).isEqualTo(REACTIVATED);
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo("market-service");

        JsonNode payload = envelope.get("payload");
        assertThat(payload.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "offer_id", "course_id", "template_id", "offer_name", "item_type", "price", "published_at");
        assertThat(payload.get("offer_id").asText()).isEqualTo(String.valueOf(offerId));
        assertThat(payload.get("course_id").asText()).isEqualTo(courseId);
        assertThat(payload.get("template_id").asText()).isEqualTo("tpl-shield-base");
        assertThat(payload.get("offer_name").asText()).isEqualTo("Escudo reforzado");
        assertThat(payload.get("item_type").asText()).isEqualTo("SHIELD");
        assertThat(payload.get("price").asInt()).isEqualTo(150);
        assertThat(payload.get("published_at").asText()).isEqualTo(reactivatedAt.toString());
    }

    @Test
    @DisplayName("the mock transport delivers the notice after commit and marks its row processed")
    void mockTransport_shouldDeliverNoticeAndMarkRowProcessed() {
        String courseId = "COURSE_US1052_T04_DELIVERY";
        Long offerId = publishAndPause(courseId);

        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId, reactivation(), USER_ID,
                PROFESSOR_ROLES);

        OutboxEventEntity row = reactivatedRowOf(courseId);
        await().atMost(DELIVERY_TIMEOUT).untilAsserted(() ->
                assertThat(outboxEventRepository.findById(row.getId()))
                        .hasValueSatisfying(delivered -> assertThat(delivered.isProcessed()).isTrue()));
    }

    // ---- Actor matrix: ADMIN, GESTOR and MS never notify ----

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = UserRole.class, names = {"ADMIN", "GESTOR"})
    @DisplayName("publishOffer by ADMIN or GESTOR creates the offer and writes no notice")
    void publishOffer_byAdministrativeRole_shouldWriteNoNotice(UserRole role) {
        String courseId = "COURSE_US1052_T04_PUBLISH_" + role.name();

        CourseCatalogManageDto created =
                catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, shieldRequest(), actorOf(role), Set.of(role));

        assertThat(created.isActive()).isTrue();
        assertThat(noticeTypesOf(courseId)).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = UserRole.class, names = {"ADMIN", "GESTOR"})
    @DisplayName("updateOffer reactivating a paused offer by ADMIN or GESTOR writes no notice")
    void updateOfferReactivation_byAdministrativeRole_shouldWriteNoNotice(UserRole role) {
        String courseId = "COURSE_US1052_T04_UPDATE_" + role.name();
        Long offerId = publishAndPause(courseId);

        CourseCatalogManageDto updated =
                catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId, reactivation(), actorOf(role), Set.of(role));

        assertThat(updated.isActive()).isTrue();
        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("MS is rejected by publishOffer and updateOffer and leaves no notice")
    void offerWriteRoutes_byMs_shouldBeRejectedWithoutNotice() {
        String courseId = "COURSE_US1052_T04_MS_WRITE";
        Long offerId = publishAndPause(courseId);
        Set<UserRole> msRoles = Set.of(UserRole.MS);

        assertThatThrownBy(() -> catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, shieldRequest(), USER_ID, msRoles))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatThrownBy(() -> catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId, reactivation(), USER_ID, msRoles))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("updateOffer reactivating a paused offer by an ADMIN who is also PROFESSOR"
            + " writes one reactivation notice")
    void updateOfferReactivation_byAdminWhoIsProfessor_shouldWriteOneReactivatedNotice() {
        String courseId = "COURSE_US1052_T04_UPDATE_ADMIN_PROFESSOR";
        Long offerId = publishAndPause(courseId);

        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId, reactivation(), USER_ID,
                ADMIN_AND_PROFESSOR);

        assertThat(noticeTypesOf(courseId)).containsExactlyInAnyOrder(PUBLISHED, REACTIVATED);
    }

    // ---- Stock changes never notify ----

    @Test
    @DisplayName("changing the stock of an active offer, to finite or unlimited, writes no notice")
    void stockChangeOnActiveOffer_shouldWriteNoNotice() {
        String courseId = "COURSE_US1052_T04_STOCK_ACTIVE";
        Long offerId = publish(courseId);

        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId,
                CatalogOfferUpdateDto.builder().totalStock(20).build(), USER_ID, PROFESSOR_ROLES);
        catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId,
                CatalogOfferUpdateDto.builder().unlimitedStock(true).build(), USER_ID, PROFESSOR_ROLES);

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("changing the stock of a paused offer, without activating it, writes no notice")
    void stockChangeOnPausedOffer_shouldWriteNoNotice() {
        String courseId = "COURSE_US1052_T04_STOCK_PAUSED";
        Long offerId = publishAndPause(courseId);

        CourseCatalogManageDto updated = catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId,
                CatalogOfferUpdateDto.builder().totalStock(5).build(), USER_ID, PROFESSOR_ROLES);

        assertThat(updated.isActive()).isFalse();
        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    // ---- Expired offers never notify ----

    @Test
    @DisplayName("a professor reactivating an expired offer through updateOffer is rejected and writes no notice")
    void expiredOffer_updateOffer_shouldBeRejectedWithoutNotice() {
        String courseId = "COURSE_US1052_T04_EXPIRED_UPDATE";
        Long offerId = publishPauseAndExpire(courseId);

        assertThatThrownBy(() -> catalogManageService.updateOffer(TestOrganizations.ORG_A, 
                courseId, offerId, reactivation(), USER_ID, PROFESSOR_ROLES))
                .isInstanceOf(OfferUpdateNotAllowedException.class);

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }

    @Test
    @DisplayName("an ADMIN who is also PROFESSOR reactivating an expired offer through updateOffer"
            + " writes no notice")
    void expiredOffer_updateOffer_byAdminWhoIsProfessor_shouldWriteNoNotice() {
        String courseId = "COURSE_US1052_T04_EXPIRED_ADMIN_PROFESSOR";
        Long offerId = publishPauseAndExpire(courseId);

        assertThatThrownBy(() -> catalogManageService.updateOffer(TestOrganizations.ORG_A, courseId, offerId,
                reactivation(), USER_ID, ADMIN_AND_PROFESSOR))
                .isInstanceOf(OfferUpdateNotAllowedException.class);
        assertThat(offerRepository.findById(offerId).orElseThrow().getActive()).isFalse();

        assertThat(noticeTypesOf(courseId)).containsExactly(PUBLISHED);
    }
}
