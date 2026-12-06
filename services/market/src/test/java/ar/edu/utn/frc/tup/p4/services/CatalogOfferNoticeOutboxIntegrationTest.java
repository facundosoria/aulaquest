package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClientStub;
import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.dtos.manage.CatalogOfferPublishDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.CourseCatalogManageDto;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for US-1052 T02 on the {@code mock} transport and the
 * real database: publishing an offer as a professor writes its
 * {@code CATALOG_OFFER_PUBLISHED} outbox row in the same transaction, with
 * the envelope and payload of the contract (checked in full by US-1052 T04),
 * and a rollback of that transaction leaves no row. Each test uses its own course
 * id, so rows written by other tests on the shared in-memory database do not
 * interfere.
 */
@SpringBootTest
@DisplayName("US-1052 T02: offer notices are written to the outbox in the offer's transaction")
class CatalogOfferNoticeOutboxIntegrationTest {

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

    @Autowired
    private CourseCatalogManageService catalogManageService;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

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

    private List<OutboxEventEntity> offerRowsOf(String courseId) {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_OFFER.equals(row.getAggregateType()))
                .filter(row -> courseId.equals(row.getMessageKey()))
                .toList();
    }

    @Test
    @DisplayName("publishOffer by a professor leaves exactly one CATALOG_OFFER_PUBLISHED row keyed by the course,"
            + " with the contract envelope and payload and no stock")
    void publishOffer_shouldWriteOnePublishedNoticeRow() throws Exception {
        String courseId = "COURSE_US1052_T02_COMMIT";
        CatalogOfferPublishDto request = shieldRequest();
        request.setTotalStock(10);

        Instant before = Instant.now();
        CourseCatalogManageDto created =
                catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, request, PROFESSOR_ID, PROFESSOR_ROLES);
        Instant after = Instant.now();

        List<OutboxEventEntity> rows = offerRowsOf(courseId);
        assertThat(rows).hasSize(1);
        OutboxEventEntity row = rows.get(0);
        assertThat(row.getAggregateId()).isEqualTo(created.getId());
        assertThat(row.getEventType()).isEqualTo("CATALOG_OFFER_PUBLISHED");
        assertThat(row.getTopic()).isEqualTo("market.events");

        JsonNode envelope = new ObjectMapper().readTree(row.getPayload());
        assertThat(envelope.get("event_id").asText()).isEqualTo(row.getId().toString());
        assertThat(envelope.get("event_type").asText()).isEqualTo("CATALOG_OFFER_PUBLISHED");
        assertThat(envelope.get("event_version").asInt()).isEqualTo(1);
        assertThat(envelope.get("producer").asText()).isEqualTo("market-service");

        JsonNode payload = envelope.get("payload");
        assertThat(payload.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "offer_id", "course_id", "template_id", "offer_name", "item_type", "price", "published_at");
        assertThat(payload.get("offer_id").isTextual()).isTrue();
        assertThat(payload.get("offer_id").asText()).isEqualTo(String.valueOf(created.getId()));
        assertThat(payload.get("course_id").asText()).isEqualTo(courseId);
        assertThat(payload.get("template_id").asText()).isEqualTo("tpl-shield-base");
        assertThat(payload.get("offer_name").asText()).isEqualTo("Escudo anti-error");
        assertThat(payload.get("item_type").asText()).isEqualTo("SHIELD");
        assertThat(payload.get("price").asInt()).isEqualTo(120);
        assertThat(Instant.parse(payload.get("published_at").asText())).isBetween(before, after);
    }

    @Test
    @DisplayName("a rolled-back publishOffer leaves no notice row")
    void publishOffer_shouldLeaveNoNoticeRow_whenTransactionRollsBack() {
        String courseId = "COURSE_US1052_T02_ROLLBACK";

        transactionTemplate.executeWithoutResult(status -> {
            catalogManageService.publishOffer(TestOrganizations.ORG_A, courseId, shieldRequest(), PROFESSOR_ID, PROFESSOR_ROLES);
            assertThat(offerRowsOf(courseId)).hasSize(1);
            status.setRollbackOnly();
        });

        assertThat(offerRowsOf(courseId)).isEmpty();
    }
}
