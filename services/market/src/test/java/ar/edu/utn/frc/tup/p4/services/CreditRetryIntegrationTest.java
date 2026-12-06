package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.OrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderCreditRetryEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.listeners.AccountingItemCreditFailedEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AccountingLifePurchaseEventHandler;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.CreditRetryKind;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.CourseCatalogOfferRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderCreditRetryRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProcessedEventRepository;
import ar.edu.utn.frc.tup.p4.services.impl.ItemProvisionDispatcher;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end resends after Accounting answers {@code TECHNICAL_FAILURE}
 * (tpi-market#427): the order is left waiting, the job copies the original
 * command into a new envelope, and the order gets its final outcome only when
 * the resends run out.
 */
@SpringBootTest
@DisplayName("tpi-market#427: credit resends after TECHNICAL_FAILURE")
class CreditRetryIntegrationTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String ACCOUNTING_PRODUCER = "tema-08-accounting-service";

    @Autowired
    private AccountingItemCreditFailedEventHandler itemCreditFailedHandler;

    @Autowired
    private AccountingLifePurchaseEventHandler lifePurchaseHandler;

    @Autowired
    private CreditRetryService creditRetryService;

    @Autowired
    private ItemProvisionDispatcher itemProvisionDispatcher;

    @Autowired
    private OrderEventPublisher orderEventPublisher;

    @Autowired
    private MessagingProperties messagingProperties;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CourseCatalogOfferRepository offerRepository;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private OrderCreditRetryRepository retryRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @AfterEach
    void tearDown() {
        retryRepository.deleteAll();
        orderRepository.deleteAll();
        offerRepository.deleteAll();
        outboxEventRepository.deleteAll();
        processedEventRepository.deleteAll();
    }

    @Test
    @DisplayName("An item order is resent twice and cancelled only when the third answer is TECHNICAL_FAILURE")
    void itemOrderIsResentThenCancelled() throws Exception {
        CourseCatalogOfferEntity offer = offerRepository.save(shieldOffer());
        OrderEntity order = orderRepository.save(itemOrder(offer.getId()));
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                itemProvisionDispatcher.dispatch(order, offer));

        itemCreditFailed(order, "TECHNICAL_FAILURE");

        assertThat(reload(order).getStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(order.getId(), "HOLD_RELEASE_REQUESTED"))
                .isEmpty();
        OrderCreditRetryEntity retry = retryRepository.findById(order.getId()).orElseThrow();
        assertThat(retry.getKind()).isEqualTo(CreditRetryKind.ITEM);
        assertThat(retry.getNextResendAt()).isNotNull();

        makeDueAndResend(order);
        itemCreditFailed(order, "TECHNICAL_FAILURE");
        assertThat(reload(order).getStatus()).isEqualTo(OrderStatus.ITEM_PROVISION_REQUESTED);
        makeDueAndResend(order);

        List<OutboxEventEntity> sent = commands(order, "ITEM_CONFIRMED");
        assertThat(sent).hasSize(3);
        assertSamePayloadWithNewIds(sent);
        assertThat(retryRepository.findById(order.getId()).orElseThrow().getResends()).isEqualTo(2);

        itemCreditFailed(order, "TECHNICAL_FAILURE");

        OrderEntity cancelled = reload(order);
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.getCancellationReason()).isEqualTo(OrderCancellationReason.ITEM_CREDIT_FAILED);
        assertThat(outboxEventRepository.findByAggregateIdAndEventType(order.getId(), "HOLD_RELEASE_REQUESTED"))
                .hasSize(1);
    }

    @Test
    @DisplayName("A life order is resent three times and marked charged but not credited only after the fourth answer")
    void lifeOrderIsResentThenMarked() throws Exception {
        OrderEntity order = orderRepository.save(lifeOrder());
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                orderEventPublisher.publishForOrder(messagingProperties.getTopics().getMarketEvents(),
                        order.getOrganizationId(), EventEnvelope.of("LIFE_PURCHASE_CONFIRMED",
                                messagingProperties.getProducer(), new LifePurchaseConfirmedPayloadDto(
                                        order.getStudentId(), COURSE_ID, order.bankOrderId(), 2, order.getId()))));

        for (int resend = 0; resend < 3; resend++) {
            lifePurchaseRejected(order, "TECHNICAL_FAILURE");
            assertThat(reload(order).getSettlementMark()).isNull();
            makeDueAndResend(order);
        }

        List<OutboxEventEntity> sent = commands(order, "LIFE_PURCHASE_CONFIRMED");
        assertThat(sent).hasSize(4);
        assertSamePayloadWithNewIds(sent);

        lifePurchaseRejected(order, "TECHNICAL_FAILURE");

        OrderEntity marked = reload(order);
        assertThat(marked.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(marked.getSettlementMark()).isEqualTo(OrderSettlementMark.SETTLED_UNCREDITED);
        assertThat(marked.getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.TECHNICAL_FAILURE);
    }

    @Test
    @DisplayName("A final reason on a life order still marks it at once, with no resend")
    void lifeOrderFinalReasonMarksAtOnce() {
        OrderEntity order = orderRepository.save(lifeOrder());

        lifePurchaseRejected(order, "ACCOUNT_INACTIVE");

        assertThat(reload(order).getUncreditedReason()).isEqualTo(LifeCreditRejectionReason.ACCOUNT_INACTIVE);
        assertThat(retryRepository.findById(order.getId())).isEmpty();
    }

    private void makeDueAndResend(OrderEntity order) {
        jdbcTemplate.update("UPDATE order_credit_retries SET next_resend_at = ? WHERE order_id = ?",
                LocalDateTime.now().minusSeconds(1), order.getId());
        creditRetryService.resendDue();
    }

    private void assertSamePayloadWithNewIds(List<OutboxEventEntity> sent) throws Exception {
        JsonNode original = objectMapper.readTree(sent.getFirst().getPayload());
        for (OutboxEventEntity row : sent.subList(1, sent.size())) {
            JsonNode resent = objectMapper.readTree(row.getPayload());
            assertThat(resent.get("payload")).isEqualTo(original.get("payload"));
            assertThat(resent.get("event_id")).isNotEqualTo(original.get("event_id"));
            assertThat(resent.get("organization_id")).isEqualTo(original.get("organization_id"));
            assertThat(row.getTopic()).isEqualTo(sent.getFirst().getTopic());
        }
        assertThat(sent.stream().map(OutboxEventEntity::getId).distinct()).hasSize(sent.size());
    }

    private List<OutboxEventEntity> commands(OrderEntity order, String eventType) {
        return outboxEventRepository.findByAggregateTypeAndAggregateIdAndEventType(
                        OutboxEventEntity.AGGREGATE_ORDER, order.getId(), eventType).stream()
                .sorted(Comparator.comparing(OutboxEventEntity::getCreatedAt))
                .toList();
    }

    private OrderEntity reload(OrderEntity order) {
        return orderRepository.findById(order.getId()).orElseThrow();
    }

    private void itemCreditFailed(OrderEntity order, String reason) {
        itemCreditFailedHandler.handle(new EventEnvelope<>(UUID.randomUUID(),
                AccountingItemCreditFailedEventHandler.EVENT_TYPE_ITEM_CREDIT_FAILED, 1, Instant.now(),
                ACCOUNTING_PRODUCER, new ItemCreditFailedPayloadDto(order.getStudentId(), COURSE_ID,
                        order.getOrderRef().toString(), reason, "Technical failure"))
                .withOrganization(TestOrganizations.ORG_A));
    }

    private void lifePurchaseRejected(OrderEntity order, String reason) {
        lifePurchaseHandler.handle(new EventEnvelope<>(UUID.randomUUID(),
                AccountingLifePurchaseEventHandler.EVENT_TYPE_LIFE_PURCHASE_REJECTED, 1, Instant.now(),
                ACCOUNTING_PRODUCER, new LifePurchaseRejectedPayloadDto(order.getOrderRef().toString(),
                        order.getStudentId(), COURSE_ID, 2, reason, "Technical failure"))
                .withOrganization(TestOrganizations.ORG_A));
    }

    private static CourseCatalogOfferEntity shieldOffer() {
        return CourseCatalogOfferEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .templateId("tmpl-shield")
                .itemType(ItemType.SHIELD)
                .customName("Escudo")
                .coinPrice(250)
                .charges(3)
                .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY)
                .active(true)
                .deleted(false)
                .build();
    }

    private static OrderEntity itemOrder(Long offerId) {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                // No simulated mock reply for this student, so only the test answers.
                .studentId(MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID)
                .offerId(offerId)
                .itemType(ItemType.SHIELD)
                .offerName("Escudo")
                .quantity(1)
                .appliedPrice(new BigDecimal("250.00"))
                .status(OrderStatus.ITEM_PROVISION_REQUESTED)
                .holdId("hold-427-item")
                .holdGrantedAt(now)
                .holdExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(30))
                .orderRef(UUID.randomUUID())
                .idempotencyKey("idemp-427-item-" + System.nanoTime())
                .deleted(false)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }

    private static OrderEntity lifeOrder() {
        LocalDateTime now = LocalDateTime.now();
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .courseId(COURSE_ID)
                .studentId("usr-student-427-life")
                .offerId(9L)
                .itemType(ItemType.LIFE)
                .offerName("Vida")
                .quantity(2)
                .appliedPrice(new BigDecimal("100.00"))
                .status(OrderStatus.CONFIRMED)
                .holdId("hold-427-life")
                .orderRef(UUID.randomUUID())
                .idempotencyKey("idemp-427-life-" + System.nanoTime())
                .deleted(false)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
