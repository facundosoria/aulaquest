package ar.edu.utn.frc.tup.p4.contracts;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxCatalogEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxItemRevokeClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxWriter;
import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankCollectivePurchaseConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldExpiryExtendRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.events.CatalogOfferNoticePayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.LifePurchaseConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.GoalSettlementType;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Producer contract of {@code organization_id} (identity adoption, B3): every command and event Market
 * writes to the outbox through its real publishers carries the organization of its row in the envelope, in
 * snake_case, between {@code producer} and {@code payload}. Neither Accounting nor the consumers of
 * {@code market.events} have confirmed the field yet (questions 15 and 7 of
 * {@code docs/identity-questions.md}); Accounting reads the envelope as a JSON tree and tolerates it.
 */
@DisplayName("Producers: every outbox envelope carries organization_id")
class OutboxProducersOrganizationContractTest {

    private static final UUID ORG = TestOrganizations.ORG_B;
    private static final UUID ORDER_REF = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String STUDENT_ID = "usr-student-001";
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String ACCOUNTING_TOPIC = "accounting.events";
    private static final String MARKET_TOPIC = "market.events";
    private static final List<String> ENVELOPE_FIELDS = List.of(
            "event_id", "event_type", "event_version", "timestamp", "producer", "organization_id", "payload");

    private final ObjectMapper mapper = new MappersConfig().objectMapper();
    private final List<OutboxEventEntity> rows = new ArrayList<>();
    private OutboxWriter writer;

    @BeforeEach
    void setUp() {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(invocation -> {
            OutboxEventEntity row = invocation.getArgument(0);
            rows.add(row);
            return row;
        });
        writer = new OutboxWriter(repository, mapper);
        TransactionSynchronizationManager.setActualTransactionActive(true);
    }

    @AfterEach
    void clearTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    private SagaRouting orderRouting() {
        return new SagaRouting(42L, STUDENT_ID, ORG);
    }

    private SagaRouting goalRouting() {
        return SagaRouting.goal(9L, COURSE_ID, ORDER_REF.toString(), ORG);
    }

    private void assertEveryRowCarriesTheOrganization(int expectedRows) throws Exception {
        assertThat(rows).hasSize(expectedRows);
        for (OutboxEventEntity row : rows) {
            JsonNode envelope = mapper.readTree(row.getPayload());
            assertThat(row.getOrganizationId()).as(row.getEventType()).isEqualTo(ORG);
            assertThat(envelope.path("organization_id").asText()).as(row.getEventType()).isEqualTo(ORG.toString());
            assertThat(envelope.has("organizationId")).as(row.getEventType()).isFalse();
            List<String> names = new ArrayList<>();
            envelope.fieldNames().forEachRemaining(names::add);
            assertThat(names).as(row.getEventType()).containsExactlyElementsOf(ENVELOPE_FIELDS);
        }
    }

    @Test
    @DisplayName("the six hold commands and the item revocation sent to accounting.events carry the organization")
    void accountingCommandsCarryTheOrganizationOfTheirRow() throws Exception {
        OutboxBankHoldClient bank = new OutboxBankHoldClient(writer, new MessagingProperties());
        OutboxItemRevokeClient revoke = new OutboxItemRevokeClient(writer, new MessagingProperties());

        bank.requestHold(orderRouting(), new BankHoldRequestDto(ORDER_REF.toString(), STUDENT_ID, COURSE_ID,
                "DIRECT_PURCHASE", new BigDecimal("350.00"), null));
        bank.confirmHold(orderRouting(), new BankHoldConfirmRequestDto(null, "hld-77"));
        bank.releaseHold(orderRouting(), new BankHoldReleaseRequestDto(null, "hld-77",
                BankHoldReleaseReason.PURCHASE_NOT_COMPLETED));
        bank.increaseHold(orderRouting(), new BankHoldIncreaseRequestDto("hld-77", new BigDecimal("250.00")));
        bank.extendHoldsExpiry(goalRouting(), new HoldExpiryExtendRequestDto(ORDER_REF.toString(), COURSE_ID,
                Instant.parse("2026-11-15T18:00:00Z")));
        bank.confirmCollectivePurchase(goalRouting(), new BankCollectivePurchaseConfirmRequestDto(
                ORDER_REF.toString(), COURSE_ID, List.of("hld-1", "hld-2"), new BigDecimal("500.00"),
                GoalSettlementType.GOAL_REACHED));
        revoke.requestRevoke(orderRouting(), new ItemRevokeRequestedPayloadDto(null, ORDER_REF.toString(),
                STUDENT_ID, COURSE_ID, "PURCHASE_NOT_COMPLETED"));

        assertEveryRowCarriesTheOrganization(7);
        assertThat(rows).extracting(OutboxEventEntity::getTopic).containsOnly(ACCOUNTING_TOPIC);
        assertThat(rows).extracting(OutboxEventEntity::getEventType).containsExactly("HOLD_CREATE_REQUESTED",
                "HOLD_CONFIRM_REQUESTED", "HOLD_RELEASE_REQUESTED", "HOLD_INCREASE_REQUESTED",
                "HOLD_EXPIRY_EXTEND_REQUESTED", "COLLECTIVE_PURCHASE_CONFIRM_REQUESTED", "ITEM_REVOKE_REQUESTED");
    }

    @Test
    @DisplayName("the life purchase and the catalog notice published on market.events carry the organization")
    void marketEventsCarryTheOrganizationOfTheirRow() throws Exception {
        new OutboxOrderEventPublisher(writer).publishForOrder(MARKET_TOPIC, ORG,
                EventEnvelope.of("LIFE_PURCHASE_CONFIRMED", "market-service", new LifePurchaseConfirmedPayloadDto(
                        STUDENT_ID, COURSE_ID, ORDER_REF.toString(), 2, 42L)));
        new OutboxCatalogEventPublisher(writer).publish(MARKET_TOPIC, ORG, 12L, COURSE_ID,
                EventEnvelope.of("CATALOG_OFFER_PUBLISHED", "market-service", new CatalogOfferNoticePayloadDto(
                        "12", COURSE_ID, "TPL_SHIELD_BASIC", "Escudo anti-error", ItemType.SHIELD, 120,
                        Instant.now())));

        assertEveryRowCarriesTheOrganization(2);
        assertThat(rows).extracting(OutboxEventEntity::getTopic).containsOnly(MARKET_TOPIC);
    }

    @Test
    @DisplayName("two organizations publishing equal commands never share an organization_id")
    void eachRowCarriesItsOwnOrganization() throws Exception {
        OutboxBankHoldClient bank = new OutboxBankHoldClient(writer, new MessagingProperties());
        BankHoldRequestDto request = new BankHoldRequestDto(ORDER_REF.toString(), STUDENT_ID, COURSE_ID,
                "DIRECT_PURCHASE", BigDecimal.TEN, null);

        bank.requestHold(new SagaRouting(1L, STUDENT_ID, TestOrganizations.ORG_A), request);
        bank.requestHold(new SagaRouting(2L, STUDENT_ID, TestOrganizations.ORG_B), request);

        assertThat(rows).extracting(row -> mapper.readTree(row.getPayload()).path("organization_id").asText())
                .containsExactly(TestOrganizations.ORG_A.toString(), TestOrganizations.ORG_B.toString());
    }
}
