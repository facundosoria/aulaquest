package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxResourceChangedPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxWriter;
import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestPrizeRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.ChestInvalidParametersException;
import ar.edu.utn.frc.tup.p4.exceptions.ChestStateConflictException;
import ar.edu.utn.frc.tup.p4.mappers.ChestMapper;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.ChestRewardKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.services.impl.ChestCoinPrizePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ChestEvaluator;
import ar.edu.utn.frc.tup.p4.services.impl.ChestManageServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeMerger;
import ar.edu.utn.frc.tup.p4.services.impl.ChestPrizeResolver;
import ar.edu.utn.frc.tup.p4.services.impl.ChestRules;
import ar.edu.utn.frc.tup.p4.services.impl.ChestXpPrizePolicy;
import ar.edu.utn.frc.tup.p4.services.impl.TtlBoostPolicy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The chest writers with the real outbox publisher, one transaction per
 * call (tpi-market#445): each successful operation leaves exactly one
 * {@code RESOURCE_CHANGED} row; a rejected request or a rollback leaves none.
 */
@DataJpaTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ChestManageServiceImpl.class, ChestRules.class, ChestEvaluator.class, ChestPrizeResolver.class,
        ChestPrizeMerger.class, ChestMapper.class, TtlBoostPolicy.class, ChestCoinPrizePolicy.class,
        ChestXpPrizePolicy.class, OutboxResourceChangedPublisher.class, OutboxWriter.class,
        MessagingProperties.class, MappersConfig.class})
@DisplayName("ChestManageServiceImpl: one RESOURCE_CHANGED outbox row per committed operation")
class ChestResourceChangedOutboxTest {

    private static final String COURSE = "3f1c9a52-6e0b-4d5e-9a7c-1b2d3e4f5a6b";
    private static final String PROFESSOR = "professor-a";

    @Autowired
    private ChestManageServiceImpl service;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private ChestRepository chestRepository;

    @Autowired
    private ChestRewardRepository rewardRepository;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private Long offerId;

    @BeforeEach
    void setUp() {
        offerId = offerRepository.save(CourseCatalogOfferEntity.builder().organizationId(ORG_A).courseId(COURSE)
                .templateId("tpl-shield").itemType(ItemType.SHIELD).customName("Escudo").coinPrice(40).charges(3)
                .applicableChallenges(ChallengeApplicability.ALL).active(true).deleted(false).build()).getId();
    }

    @AfterEach
    void cleanUp() {
        outboxEventRepository.deleteAll();
        rewardRepository.deleteAll();
        chestRepository.deleteAll();
        offerRepository.deleteAll();
    }

    @Test
    @DisplayName("create, update, publish, deactivate and discard: one row each, scoped to the chest")
    void everyOperation_writesOneRow() throws Exception {
        Long chestId = service.create(ORG_A, COURSE, PROFESSOR, request(null)).chestId();
        assertLastSignal(1, chestId);
        service.update(ORG_A, COURSE, chestId, request(0L));
        assertLastSignal(2, chestId);
        service.publish(ORG_A, COURSE, chestId);
        assertLastSignal(3, chestId);
        service.deactivate(ORG_A, COURSE, chestId);
        assertLastSignal(4, chestId);
        Long draftId = service.create(ORG_A, COURSE, PROFESSOR, request(null)).chestId();
        assertLastSignal(5, draftId);
        service.discard(ORG_A, COURSE, draftId);
        assertLastSignal(6, draftId);
    }

    @Test
    @DisplayName("rejected requests write no row")
    void rejectedRequests_writeNothing() {
        assertThatThrownBy(() -> service.create(ORG_A, COURSE, PROFESSOR,
                ChestRequestDto.builder().name("Cofre").coinPrice(100).prizes(List.of()).build()))
                .isInstanceOf(ChestInvalidParametersException.class);
        assertThat(signals()).isEmpty();

        Long chestId = service.create(ORG_A, COURSE, PROFESSOR, request(null)).chestId();
        service.publish(ORG_A, COURSE, chestId);
        assertThatThrownBy(() -> service.publish(ORG_A, COURSE, chestId))
                .isInstanceOf(ChestStateConflictException.class);
        assertThatThrownBy(() -> service.discard(ORG_A, COURSE, chestId))
                .isInstanceOf(ChestStateConflictException.class);
        assertThat(signals()).hasSize(2);
    }

    @Test
    @DisplayName("a rollback after the write leaves neither the chest nor the row")
    void rollback_writesNothing() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.create(ORG_A, COURSE, PROFESSOR, request(null));
            status.setRollbackOnly();
        });

        assertThat(chestRepository.count()).isZero();
        assertThat(signals()).isEmpty();
    }

    @Test
    @DisplayName("create and publish of one chest in one transaction write one row")
    void sameChestTwiceInOneTransaction_writesOneRow() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Long chestId = service.create(ORG_A, COURSE, PROFESSOR, request(null)).chestId();
            service.publish(ORG_A, COURSE, chestId);
        });

        assertThat(signals()).hasSize(1);
    }

    private void assertLastSignal(int expectedRows, Long chestId) throws Exception {
        List<OutboxEventEntity> rows = signals();
        assertThat(rows).hasSize(expectedRows);
        OutboxEventEntity last = rows.stream().filter(row -> row.getAggregateId().equals(chestId))
                .max(java.util.Comparator.comparing(OutboxEventEntity::getCreatedAt)).orElseThrow();
        assertThat(last.getTopic()).isEqualTo("market.events");
        assertThat(last.getMessageKey()).isEqualTo(COURSE);
        assertThat(last.getOrganizationId()).isEqualTo(ORG_A);
        JsonNode payload = objectMapper.readTree(last.getPayload()).path("payload");
        assertThat(payload.path("resource").asText()).isEqualTo("market.chests");
        assertThat(payload.path("audience").asText()).isEqualTo("course_staff");
        assertThat(payload.path("scope").path("course_id").asText()).isEqualTo(COURSE);
        assertThat(payload.path("scope").path("chest_id").asText()).isEqualTo(chestId.toString());
    }

    private List<OutboxEventEntity> signals() {
        return outboxEventRepository.findAll().stream()
                .filter(row -> OutboxEventEntity.AGGREGATE_RESOURCE_CHANGED.equals(row.getAggregateType()))
                .toList();
    }

    private ChestRequestDto request(Long version) {
        return ChestRequestDto.builder().name("Cofre").coinPrice(100).version(version)
                .prizes(List.of(new ChestPrizeRequestDto(ChestRewardKind.ITEM, offerId, null, null))).build();
    }
}
