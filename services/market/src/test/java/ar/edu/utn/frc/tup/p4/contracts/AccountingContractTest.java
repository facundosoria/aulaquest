package ar.edu.utn.frc.tup.p4.contracts;

import ar.edu.utn.frc.tup.p4.clients.impl.OutboxBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxItemRevokeClient;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxOrderEventPublisher;
import ar.edu.utn.frc.tup.p4.clients.impl.OutboxWriter;
import ar.edu.utn.frc.tup.p4.configs.MappersConfig;
import ar.edu.utn.frc.tup.p4.configs.MessagingProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifePurchaseRejectedPayloadDto;
import ar.edu.utn.frc.tup.p4.models.enums.ItemCreditFailureReason;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokeFailedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.ItemRevokedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.accounting.LifeCreditedPayloadDto;
import ar.edu.utn.frc.tup.p4.models.enums.LifeMovementType;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldReleaseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemConfirmedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.ItemRevokeRequestedPayloadDto;
import ar.edu.utn.frc.tup.p4.dtos.events.SagaRouting;
import ar.edu.utn.frc.tup.p4.dtos.manage.OfferConfigurationRequestDto;
import ar.edu.utn.frc.tup.p4.entities.AuctionBidEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionEntity;
import ar.edu.utn.frc.tup.p4.entities.AuctionItemSnapshot;
import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalContributionEntity;
import ar.edu.utn.frc.tup.p4.entities.GoalEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.listeners.AccountingHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AuctionBidHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.AuctionLoserChargeAnswerHandler;
import ar.edu.utn.frc.tup.p4.listeners.AuctionLoserReleaseAnswerHandler;
import ar.edu.utn.frc.tup.p4.listeners.AuctionWinnerSettlementAnswerHandler;
import ar.edu.utn.frc.tup.p4.listeners.GoalHoldEventHandler;
import ar.edu.utn.frc.tup.p4.listeners.GoalHoldExpiryExtensionHandler;
import ar.edu.utn.frc.tup.p4.listeners.SagaEventParser;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldReleaseReason;
import ar.edu.utn.frc.tup.p4.models.enums.ChallengeApplicability;
import ar.edu.utn.frc.tup.p4.models.enums.GoalBenefitType;
import ar.edu.utn.frc.tup.p4.models.enums.GoalContributionStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalItemDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.GoalStatus;
import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.AuctionBidRepository;
import ar.edu.utn.frc.tup.p4.repositories.GoalContributionRepository;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.repositories.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionItemDeliveryDispatcher;
import ar.edu.utn.frc.tup.p4.services.impl.GoalItemDeliveryDispatcher;
import ar.edu.utn.frc.tup.p4.services.impl.HoldOwnerResolverImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.services.impl.ItemConfirmedIconPolicy;
import ar.edu.utn.frc.tup.p4.services.impl.ItemProvisionDispatcher;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.skyscreamer.jsonassert.Customization;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import org.skyscreamer.jsonassert.comparator.CustomComparator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;

/**
 * Contract tests asserting compatibility with the Accounting microservice
 * (Tema 08) message specification (US-5231 T02, DEC-008, DEC-009).
 *
 * <p>Validates canonical 6-field envelope constraints, fixture correlation
 * chains, real outbox producers serialization, real event handler dispatching,
 * and item provisioning contracts (ITEM_CONFIRMED and ITEM_CREDITED).</p>
 */
@DisplayName("US-5231 T02: Accounting Contract Tests")
class AccountingContractTest {

    private static final String CONTRACTS_BASE_PATH = "/contracts/accounting/";
    private static final Pattern UUID_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    private static final String FIXED_EVENT_ID = "11111111-1111-4111-8111-111111111111";
    private static final String FIXED_CORRELATION_ID = "22222222-2222-4222-8222-222222222222";
    private static final Long ORDER_ID = 42L;
    private static final String ORDER_ID_STR = "42";
    private static final String STUDENT_ID = "101";
    private static final String COURSE_ID = "COURSE-JAVA-2026";
    private static final String HOLD_ID = "hld-acc-001";

    /**
     * Complete vocabulary of 10 rejection reasons specified by Accounting (DEC-009).
     */
    private static final Set<String> TEN_ACCOUNTING_REJECTION_REASONS = Set.of(
            "ACCOUNT_NOT_FOUND",
            "ACCOUNT_INACTIVE",
            "HOLD_ALREADY_EXISTS",
            "HOLD_NOT_FOUND",
            "INVALID_HOLD_STATE",
            "INSUFFICIENT_BALANCE",
            "INVALID_AMOUNT",
            "INVALID_ORDER_TYPE",
            "INVALID_TTL",
            "MALFORMED_COMMAND"
    );

    private ObjectMapper objectMapper;
    private SagaEventParser sagaEventParser;

    @BeforeEach
    void setUp() {
        objectMapper = new MappersConfig().objectMapper();
        sagaEventParser = new SagaEventParser(objectMapper);
    }

    /**
     * Accounting's fixtures are the six-field envelope; Market adds organization_id to what it sends
     * (identity adoption, B3), so the expected message is the fixture plus that field.
     */
    private String withMarketOrganization(String fixture) {
        try {
            com.fasterxml.jackson.databind.node.ObjectNode root =
                    (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(fixture);
            root.put("organization_id", TestOrganizations.ORG_A.toString());
            return objectMapper.writeValueAsString(root);
        } catch (IOException e) {
            throw new IllegalStateException("Bad fixture", e);
        }
    }

    private String readContractFixture(String filename) {
        String path = CONTRACTS_BASE_PATH + filename;
        try (InputStream is = getClass().getResourceAsStream(path)) {
            if (is == null) {
                throw new IllegalArgumentException("Fixture not found: " + path);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read fixture: " + path, e);
        }
    }

    private <T> EventEnvelope<T> parseAccountingEvent(String json, Class<T> payloadType) {
        return sagaEventParser.parse(json, payloadType, ORG_A.toString().getBytes(StandardCharsets.UTF_8));
    }

    static Stream<String> allContractFiles() {
        return Stream.of(
                "hold-create-requested.json",
                "hold-created.json",
                "hold-rejected.json",
                "hold-confirm-requested.json",
                "hold-confirmed.json",
                "hold-release-requested.json",
                "hold-released.json",
                "hold-increase-requested.json",
                "hold-increased.json",
                "hold-expired.json",
                "item-confirmed.json",
                "item-credited.json",
                "item-revoke-requested.json",
                "life-credited.json",
                "item-credit-failed.json",
                "item-revoked.json",
                "item-revoke-failed.json",
                "purchase-refund-requested.json",
                "purchase-refunded.json",
                "purchase-refund-rejected.json"
        );
    }

    static Stream<String> accountingRejectionReasons() {
        return TEN_ACCOUNTING_REJECTION_REASONS.stream();
    }

    @Test
    @DisplayName("Market/mock revoke serialization matches the frozen contract pending Accounting ratification")
    void shouldSerializeItemRevokeRequestedWithSnakeCaseAndOrderUuid() throws Exception {
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        OutboxItemRevokeClient client = new OutboxItemRevokeClient(
                new OutboxWriter(repository, objectMapper), new MessagingProperties());
        EventEnvelope<ItemRevokeRequestedPayloadDto> fixture = sagaEventParser.parse(
                readContractFixture("item-revoke-requested.json"), ItemRevokeRequestedPayloadDto.class);
        TransactionSynchronizationManager.setActualTransactionActive(true);
        try {
            client.requestRevoke(new SagaRouting(ORDER_ID, "student-1", TestOrganizations.ORG_A), fixture.payload());
        } finally {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }
        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());
        OutboxEventEntity row = captor.getValue();
        JsonNode actual = objectMapper.readTree(row.getPayload());
        com.fasterxml.jackson.databind.node.ObjectNode expected =
                (com.fasterxml.jackson.databind.node.ObjectNode) objectMapper.readTree(
                        readContractFixture("item-revoke-requested.json"));
        expected.put("event_id", row.getId().toString());
        expected.put("timestamp", actual.path("timestamp").asText());
        expected.put("organization_id", TestOrganizations.ORG_A.toString());
        ((com.fasterxml.jackson.databind.node.ObjectNode) expected.path("payload"))
                .put("correlation_id", row.getId().toString());
        assertThat(actual).isEqualTo(expected);
        assertThat(row.getTopic()).isEqualTo("accounting.events");
        assertThat(row.getMessageKey()).isEqualTo("student-1:course-1");
        assertThat(row.getAggregateId()).isEqualTo(ORDER_ID);
    }

    @Nested
    @DisplayName("Canonical Envelope: 6 required fields")
    class CanonicalEnvelopeTests {

        @ParameterizedTest(name = "Fixture {0} must satisfy the 6-field canonical envelope structure")
        @MethodSource("ar.edu.utn.frc.tup.p4.contracts.AccountingContractTest#allContractFiles")
        void allContractFixturesComplyWithCanonicalEnvelope(String fixtureFile) throws Exception {
            String json = readContractFixture(fixtureFile);

            JsonNode root = objectMapper.readTree(json);
            assertThat(root.hasNonNull("event_id")).isTrue();
            assertThat(root.get("event_id").asText()).matches(UUID_PATTERN);

            EventEnvelope<?> envelope = sagaEventParser.parse(json, Object.class);

            assertThat(envelope.eventId()).isNotNull();
            assertThat(envelope.eventType()).isNotBlank();
            assertThat(envelope.eventVersion()).isGreaterThanOrEqualTo(1);
            assertThat(envelope.timestamp()).isNotNull();
            assertThat(envelope.producer()).isNotBlank();
            assertThat(envelope.payload()).isNotNull();
        }
    }

    @Nested
    @DisplayName("Hold Lifecycle Contract: Commands and Responses")
    class HoldLifecycleContractTests {

        @Test
        @DisplayName("HOLD_CREATE_REQUESTED: Validates orderId, studentId, courseId, orderType and amount")
        void holdCreateRequestedContract() {
            String json = readContractFixture("hold-create-requested.json");
            EventEnvelope<BankHoldRequestDto> envelope = sagaEventParser.parse(json, BankHoldRequestDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_CREATE_REQUESTED");
            assertThat(envelope.producer()).isEqualTo("market-service");

            BankHoldRequestDto payload = envelope.payload();
            assertThat(payload.orderId()).isEqualTo(ORDER_ID_STR);
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.orderType()).isIn("DIRECT_PURCHASE", "AUCTION_BID");
            assertThat(payload.amount()).isGreaterThan(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("HOLD_CREATED: Validates correlationId, holdId, and expiresAt")
        void holdCreatedContract() {
            String json = readContractFixture("hold-created.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_CREATED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            HoldEventDto payload = envelope.payload();
            assertThat(payload.correlationId()).matches(UUID_PATTERN);
            assertThat(payload.holdId()).isNotBlank();
            assertThat(payload.expiresAt()).isNotNull();
        }

        @Test
        @DisplayName("HOLD_REJECTED: Validates correlationId, holdId, reason, and message")
        void holdRejectedContract() {
            String json = readContractFixture("hold-rejected.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_REJECTED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            HoldEventDto payload = envelope.payload();
            assertThat(payload.correlationId()).matches(UUID_PATTERN);
            assertThat(payload.holdId()).isNotBlank();
            assertThat(payload.reason()).isIn(TEN_ACCOUNTING_REJECTION_REASONS);
            assertThat(payload.message()).isNotBlank();
        }

        @Test
        @DisplayName("HOLD_CONFIRM_REQUESTED: Validates holdId and correlationId")
        void holdConfirmRequestedContract() {
            String json = readContractFixture("hold-confirm-requested.json");
            EventEnvelope<BankHoldConfirmRequestDto> envelope =
                    sagaEventParser.parse(json, BankHoldConfirmRequestDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_CONFIRM_REQUESTED");
            assertThat(envelope.producer()).isEqualTo("market-service");
            assertThat(envelope.payload().holdId()).isNotBlank();
            assertThat(envelope.payload().correlationId()).matches(UUID_PATTERN);
        }

        @Test
        @DisplayName("HOLD_CONFIRMED: Validates correlationId and holdId")
        void holdConfirmedContract() {
            String json = readContractFixture("hold-confirmed.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_CONFIRMED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");
            assertThat(envelope.payload().correlationId()).matches(UUID_PATTERN);
            assertThat(envelope.payload().holdId()).isNotBlank();
        }

        @Test
        @DisplayName("HOLD_RELEASE_REQUESTED: Validates holdId, correlationId, and releaseReason")
        void holdReleaseRequestedContract() {
            String json = readContractFixture("hold-release-requested.json");
            EventEnvelope<BankHoldReleaseRequestDto> envelope =
                    sagaEventParser.parse(json, BankHoldReleaseRequestDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_RELEASE_REQUESTED");
            assertThat(envelope.producer()).isEqualTo("market-service");

            BankHoldReleaseRequestDto payload = envelope.payload();
            assertThat(payload.holdId()).isNotBlank();
            assertThat(payload.correlationId()).matches(UUID_PATTERN);
            assertThat(payload.releaseReason()).isEqualTo(BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);
        }

        @Test
        @DisplayName("HOLD_RELEASED: Validates correlationId and holdId")
        void holdReleasedContract() {
            String json = readContractFixture("hold-released.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_RELEASED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");
            assertThat(envelope.payload().correlationId()).matches(UUID_PATTERN);
            assertThat(envelope.payload().holdId()).isNotBlank();
        }

        @Test
        @DisplayName("HOLD_INCREASE_REQUESTED: Validates holdId and newTotalAmount (new total amount, not difference)")
        void holdIncreaseRequestedContract() {
            String json = readContractFixture("hold-increase-requested.json");
            EventEnvelope<BankHoldIncreaseRequestDto> envelope =
                    sagaEventParser.parse(json, BankHoldIncreaseRequestDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_INCREASE_REQUESTED");
            assertThat(envelope.producer()).isEqualTo("market-service");
            assertThat(envelope.payload().holdId()).isNotBlank();
            assertThat(envelope.payload().newTotalAmount()).isGreaterThan(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("HOLD_INCREASED: Validates correlationId, holdId, and amount")
        void holdIncreasedContract() {
            String json = readContractFixture("hold-increased.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_INCREASED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");
            assertThat(envelope.payload().correlationId()).matches(UUID_PATTERN);
            assertThat(envelope.payload().holdId()).isNotBlank();
            assertThat(envelope.payload().amount()).isGreaterThan(BigDecimal.ZERO);
        }

        @Test
        @DisplayName("HOLD_EXPIRED: Validates holdId and absence of correlationId")
        void holdExpiredContract() {
            String json = readContractFixture("hold-expired.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            assertThat(envelope.eventType()).isEqualTo("HOLD_EXPIRED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");
            assertThat(envelope.payload().correlationId()).isNull();
            assertThat(envelope.payload().holdId()).isNotBlank();
        }
    }

    @Nested
    @DisplayName("Item Provisioning Contract: ITEM_CONFIRMED and ITEM_CREDITED")
    class ItemProvisioningContractTests {

        @Test
        @DisplayName("ITEM_CONFIRMED: Validates identity fields, DEC-020 mechanics and catalogItemId placeholder convention")
        void itemConfirmedContract() {
            String json = readContractFixture("item-confirmed.json");
            EventEnvelope<ItemConfirmedPayloadDto> envelope =
                    sagaEventParser.parse(json, ItemConfirmedPayloadDto.class);

            assertThat(envelope.eventType()).isEqualTo("ITEM_CONFIRMED");
            assertThat(envelope.producer()).isEqualTo("market-service");

            ItemConfirmedPayloadDto payload = envelope.payload();
            assertThat(payload.orderId()).isEqualTo(String.valueOf(ORDER_ID));
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.catalogItemId()).matches("^ITEM-PLACEHOLDER-[1-3]$");
            assertThat(payload.itemName()).isNotBlank();
            assertThat(payload.itemType()).isEqualTo(ItemType.SHIELD);
            assertThat(payload.effect()).isNotBlank();
            assertThat(payload.maxCharges()).isPositive();
            assertThat(payload.applicableChallengeScope()).isEqualTo(ChallengeApplicability.PRACTICAL_ONLY);
            assertThat(payload.multiplier()).isNull();
            assertThat(payload.durationMinutes()).isNull();
            assertThat(payload.consumptionRule()).isNull();
            assertThat(payload.iconShape()).isEqualTo(3);
            assertThat(payload.iconVariant()).isEqualTo("amber");
        }

        @Test
        @DisplayName("ITEM_CREDITED: Validates studentId, courseId, itemInstanceId, and sourceReferenceId (= orderId)")
        void itemCreditedContract() {
            String json = readContractFixture("item-credited.json");
            EventEnvelope<ItemCreditedPayloadDto> envelope =
                    sagaEventParser.parse(json, ItemCreditedPayloadDto.class);

            assertThat(envelope.eventType()).isEqualTo("ITEM_CREDITED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            ItemCreditedPayloadDto payload = envelope.payload();
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.itemInstanceId()).isNotBlank();
            assertThat(payload.itemName()).isNotBlank();
            assertThat(payload.itemType()).isEqualTo(ItemType.LIFE);
            assertThat(payload.sourceReferenceId()).isEqualTo(ORDER_ID_STR);
        }

        @Test
        @DisplayName("LIFE_CREDITED: Validates studentId, courseId, livesAwarded, currentLives, movementType, and sourceReferenceId")
        void lifeCreditedContract() {
            String json = readContractFixture("life-credited.json");
            EventEnvelope<LifeCreditedPayloadDto> envelope =
                    sagaEventParser.parse(json, LifeCreditedPayloadDto.class);

            assertThat(envelope.eventType()).isEqualTo("LIFE_CREDITED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            LifeCreditedPayloadDto payload = envelope.payload();
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.livesAwarded()).isGreaterThanOrEqualTo(0);
            assertThat(payload.currentLives()).isGreaterThanOrEqualTo(0);
            assertThat(payload.movementType()).isEqualTo(LifeMovementType.LIFE_PURCHASE_CREDIT);
            assertThat(payload.sourceReferenceId()).isEqualTo(ORDER_ID_STR);
        }

        @Test
        @DisplayName("ITEM_CREDIT_FAILED: Validates studentId, courseId, sourceReferenceId, reason, message")
        void itemCreditFailedContract() {
            String json = readContractFixture("item-credit-failed.json");
            EventEnvelope<ItemCreditFailedPayloadDto> envelope =
                    sagaEventParser.parse(json, ItemCreditFailedPayloadDto.class);

            assertThat(envelope.eventType()).isEqualTo("ITEM_CREDIT_FAILED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            ItemCreditFailedPayloadDto payload = envelope.payload();
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.sourceReferenceId()).matches(UUID_PATTERN);
            assertThat(payload.reason()).isNotBlank();
            assertThat(payload.message()).isNotBlank();
        }

        @Test
        @DisplayName("ITEM_CREDIT_FAILED with TECHNICAL_FAILURE parses and reads as retryable (tpi-market#427)")
        void itemCreditFailedTechnicalFailureContract() {
            String json = """
                    {"event_id":"33333333-3333-4333-8333-333333333333","event_type":"ITEM_CREDIT_FAILED",
                     "event_version":1,"timestamp":"2026-11-21T12:00:00Z","producer":"tema-08-accounting-service",
                     "payload":{"student_id":"student-1","course_id":"course-1",
                     "source_reference_id":"12345678-1234-4234-8234-123456789abc",
                     "reason":"TECHNICAL_FAILURE","message":"The item could not be credited, try again"}}""";

            ItemCreditFailedPayloadDto payload = sagaEventParser.parse(json, ItemCreditFailedPayloadDto.class)
                    .payload();

            assertThat(ItemCreditFailureReason.fromWireCode(payload.reason()))
                    .isEqualTo(ItemCreditFailureReason.TECHNICAL_FAILURE);
            assertThat(ItemCreditFailureReason.fromWireCode(payload.reason()).isRetryable()).isTrue();
        }

        @Test
        @DisplayName("LIFE_PURCHASE_REJECTED with TECHNICAL_FAILURE parses and reads as retryable (tpi-market#427)")
        void lifePurchaseRejectedTechnicalFailureContract() {
            String json = """
                    {"event_id":"44444444-4444-4444-8444-444444444444","event_type":"LIFE_PURCHASE_REJECTED",
                     "event_version":1,"timestamp":"2026-11-21T12:00:00Z","producer":"tema-08-accounting-service",
                     "payload":{"order_id":"12345678-1234-4234-8234-123456789abc","student_id":"student-1",
                     "course_id":"course-1","quantity":2,"reason":"TECHNICAL_FAILURE",
                     "message":"The lives could not be credited, try again"}}""";

            LifePurchaseRejectedPayloadDto payload =
                    sagaEventParser.parse(json, LifePurchaseRejectedPayloadDto.class).payload();

            assertThat(LifeCreditRejectionReason.fromWireCode(payload.reason()))
                    .isEqualTo(LifeCreditRejectionReason.TECHNICAL_FAILURE);
            assertThat(payload.quantity()).isEqualTo(2);
        }

        @Test
        @DisplayName("ITEM_REVOKED: Validates correlationId, orderId, studentId, courseId, revokedItemCount")
        void itemRevokedContract() {
            String json = readContractFixture("item-revoked.json");
            EventEnvelope<ItemRevokedPayloadDto> envelope =
                    sagaEventParser.parse(json, ItemRevokedPayloadDto.class);

            assertThat(envelope.eventType()).isEqualTo("ITEM_REVOKED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            ItemRevokedPayloadDto payload = envelope.payload();
            assertThat(payload.correlationId()).matches(UUID_PATTERN);
            assertThat(payload.orderId()).matches(UUID_PATTERN);
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.revokedItemCount()).isGreaterThanOrEqualTo(0);
        }

        @Test
        @DisplayName("ITEM_REVOKE_FAILED: Validates correlationId, orderId, studentId, courseId, reason, message")
        void itemRevokeFailedContract() {
            String json = readContractFixture("item-revoke-failed.json");
            EventEnvelope<ItemRevokeFailedPayloadDto> envelope =
                    sagaEventParser.parse(json, ItemRevokeFailedPayloadDto.class);

            assertThat(envelope.eventType()).isEqualTo("ITEM_REVOKE_FAILED");
            assertThat(envelope.producer()).isEqualTo("tema-08-accounting-service");

            ItemRevokeFailedPayloadDto payload = envelope.payload();
            assertThat(payload.correlationId()).matches(UUID_PATTERN);
            assertThat(payload.orderId()).matches(UUID_PATTERN);
            assertThat(payload.studentId()).isNotBlank();
            assertThat(payload.courseId()).isNotBlank();
            assertThat(payload.reason()).isNotBlank();
            assertThat(payload.message()).isNotBlank();
        }
    }

    @Nested
    @DisplayName("Fixture Correlation Chain Assertions")
    class FixtureCorrelationChainTests {

        @Test
        @DisplayName("HOLD_CREATED correlationId matches HOLD_CREATE_REQUESTED eventId")
        void holdCreatedChainsToHoldCreateRequested() {
            EventEnvelope<?> cmd = sagaEventParser.parse(readContractFixture("hold-create-requested.json"),
                    Object.class);
            EventEnvelope<HoldEventDto> resp = parseAccountingEvent(readContractFixture("hold-created.json"), HoldEventDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
        }

        @Test
        @DisplayName("HOLD_REJECTED correlationId matches HOLD_CREATE_REQUESTED eventId")
        void holdRejectedChainsToHoldCreateRequested() {
            EventEnvelope<?> cmd = sagaEventParser.parse(readContractFixture("hold-create-requested.json"),
                    Object.class);
            EventEnvelope<HoldEventDto> resp = parseAccountingEvent(readContractFixture("hold-rejected.json"), HoldEventDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
        }

        @Test
        @DisplayName("HOLD_CONFIRMED correlationId matches HOLD_CONFIRM_REQUESTED eventId")
        void holdConfirmedChainsToHoldConfirmRequested() {
            EventEnvelope<?> cmd = sagaEventParser.parse(readContractFixture("hold-confirm-requested.json"),
                    Object.class);
            EventEnvelope<HoldEventDto> resp = parseAccountingEvent(readContractFixture("hold-confirmed.json"), HoldEventDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
        }

        @Test
        @DisplayName("HOLD_RELEASED correlationId matches HOLD_RELEASE_REQUESTED eventId")
        void holdReleasedChainsToHoldReleaseRequested() {
            EventEnvelope<?> cmd = sagaEventParser.parse(readContractFixture("hold-release-requested.json"),
                    Object.class);
            EventEnvelope<HoldEventDto> resp = parseAccountingEvent(readContractFixture("hold-released.json"), HoldEventDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
        }

        @Test
        @DisplayName("HOLD_INCREASED correlationId matches HOLD_INCREASE_REQUESTED eventId")
        void holdIncreasedChainsToHoldIncreaseRequested() {
            EventEnvelope<?> cmd = sagaEventParser.parse(readContractFixture("hold-increase-requested.json"),
                    Object.class);
            EventEnvelope<HoldEventDto> resp = parseAccountingEvent(readContractFixture("hold-increased.json"), HoldEventDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
        }

        @Test
        @DisplayName("HOLD_EXPIRED has null correlationId and holdId matches HOLD_CREATED holdId")
        void holdExpiredChainsToHoldCreatedHoldId() {
            EventEnvelope<HoldEventDto> created = parseAccountingEvent(readContractFixture("hold-created.json"), HoldEventDto.class);
            EventEnvelope<HoldEventDto> expired = parseAccountingEvent(readContractFixture("hold-expired.json"), HoldEventDto.class);

            assertThat(expired.payload().correlationId()).isNull();
            assertThat(expired.payload().holdId()).isEqualTo(created.payload().holdId());
        }

        @Test
        @DisplayName("ITEM_CREDITED sourceReferenceId matches ITEM_CONFIRMED and HOLD_CREATE_REQUESTED orderId")
        void itemCreditedMatchesOrderIds() {
            EventEnvelope<BankHoldRequestDto> holdCmd = sagaEventParser.parse(
                    readContractFixture("hold-create-requested.json"), BankHoldRequestDto.class);
            EventEnvelope<ItemConfirmedPayloadDto> itemCmd = sagaEventParser.parse(
                    readContractFixture("item-confirmed.json"), ItemConfirmedPayloadDto.class);
            EventEnvelope<ItemCreditedPayloadDto> itemCredited = sagaEventParser.parse(
                    readContractFixture("item-credited.json"), ItemCreditedPayloadDto.class);

            assertThat(itemCredited.payload().sourceReferenceId())
                    .isEqualTo(holdCmd.payload().orderId())
                    .isEqualTo(String.valueOf(itemCmd.payload().orderId()));
        }

        @Test
        @DisplayName("ITEM_REVOKED correlationId and orderId match ITEM_REVOKE_REQUESTED eventId and orderId")
        void itemRevokedChainsToItemRevokeRequested() {
            EventEnvelope<ItemRevokeRequestedPayloadDto> cmd = sagaEventParser.parse(
                    readContractFixture("item-revoke-requested.json"), ItemRevokeRequestedPayloadDto.class);
            EventEnvelope<ItemRevokedPayloadDto> resp = sagaEventParser.parse(
                    readContractFixture("item-revoked.json"), ItemRevokedPayloadDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
            assertThat(resp.payload().orderId()).isEqualTo(cmd.payload().orderId());
        }

        @Test
        @DisplayName("ITEM_REVOKE_FAILED correlationId and orderId match ITEM_REVOKE_REQUESTED eventId and orderId")
        void itemRevokeFailedChainsToItemRevokeRequested() {
            EventEnvelope<ItemRevokeRequestedPayloadDto> cmd = sagaEventParser.parse(
                    readContractFixture("item-revoke-requested.json"), ItemRevokeRequestedPayloadDto.class);
            EventEnvelope<ItemRevokeFailedPayloadDto> resp = sagaEventParser.parse(
                    readContractFixture("item-revoke-failed.json"), ItemRevokeFailedPayloadDto.class);

            assertThat(resp.payload().correlationId()).isEqualTo(cmd.eventId().toString());
            assertThat(resp.payload().orderId()).isEqualTo(cmd.payload().orderId());
        }
    }

    @Nested
    @DisplayName("Real Outbox Producers: Serialization against Contract Schemas")
    class OutboxProducersContractTests {

        private OutboxEventRepository outboxEventRepository;
        private OutboxWriter outboxWriter;
        private OutboxBankHoldClient outboxBankHoldClient;

        @BeforeEach
        void setUpOutbox() {
            outboxEventRepository = mock(OutboxEventRepository.class);
            when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                    .thenAnswer(inv -> inv.getArgument(0));
            outboxWriter = new OutboxWriter(outboxEventRepository, objectMapper);
            outboxBankHoldClient = new OutboxBankHoldClient(outboxWriter, new MessagingProperties());
            TransactionSynchronizationManager.setActualTransactionActive(true);
        }

        @AfterEach
        void tearDownOutbox() {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }

        @Test
        @DisplayName("OutboxBankHoldClient.requestHold: produces canonical envelope and payload matching contract")
        void requestHoldOutboxSerializationMatchesContract() throws Exception {
            BankHoldRequestDto request = new BankHoldRequestDto(
                    ORDER_ID_STR, STUDENT_ID, COURSE_ID, "DIRECT_PURCHASE", new BigDecimal("150.00"), null);
            SagaRouting routing = new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A);

            outboxBankHoldClient.requestHold(routing, request);

            ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
            verify(outboxEventRepository).save(captor.capture());
            OutboxEventEntity saved = captor.getValue();

            assertThat(saved.getAggregateType()).isEqualTo("ORDER");
            assertThat(saved.getAggregateId()).isEqualTo(ORDER_ID);
            assertThat(saved.getEventType()).isEqualTo("HOLD_CREATE_REQUESTED");

            String expectedFixture = withMarketOrganization(readContractFixture("hold-create-requested.json"));
            JSONAssert.assertEquals(
                    expectedFixture,
                    saved.getPayload(),
                    new CustomComparator(
                            JSONCompareMode.STRICT,
                            new Customization("event_id", (o1, o2) -> true),
                            new Customization("timestamp", (o1, o2) -> true)
                    )
            );

            JsonNode root = objectMapper.readTree(saved.getPayload());
            assertThat(root.get("event_id").asText()).matches(UUID_PATTERN);
            assertThat(root.get("event_type").asText()).isEqualTo("HOLD_CREATE_REQUESTED");
            assertThat(root.get("event_version").asInt()).isGreaterThanOrEqualTo(1);
            assertThat(root.get("producer").asText()).isEqualTo("market-service");
            assertThat(root.get("timestamp")).isNotNull();

            JsonNode payload = root.get("payload");
            assertThat(payload.get("order_id").asText()).isEqualTo(ORDER_ID_STR);
            assertThat(payload.get("student_id").asText()).isEqualTo(STUDENT_ID);
            assertThat(payload.get("course_id").asText()).isEqualTo(COURSE_ID);
            assertThat(payload.get("order_type").asText()).isEqualTo("DIRECT_PURCHASE");
            assertThat(new BigDecimal(payload.get("amount").asText())).isEqualByComparingTo("150.00");
        }

        @Test
        @DisplayName("OutboxBankHoldClient.confirmHold: fills correlationId with eventId and matches contract")
        void confirmHoldOutboxSerializationMatchesContract() throws Exception {
            BankHoldConfirmRequestDto request = new BankHoldConfirmRequestDto(null, HOLD_ID);
            SagaRouting routing = new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A);

            outboxBankHoldClient.confirmHold(routing, request);

            ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
            verify(outboxEventRepository).save(captor.capture());
            OutboxEventEntity saved = captor.getValue();

            assertThat(saved.getEventType()).isEqualTo("HOLD_CONFIRM_REQUESTED");

            String expectedFixture = withMarketOrganization(readContractFixture("hold-confirm-requested.json"));
            JSONAssert.assertEquals(
                    expectedFixture,
                    saved.getPayload(),
                    new CustomComparator(
                            JSONCompareMode.STRICT,
                            new Customization("event_id", (o1, o2) -> true),
                            new Customization("timestamp", (o1, o2) -> true),
                            new Customization("payload.correlation_id", (o1, o2) -> true)
                    )
            );

            JsonNode root = objectMapper.readTree(saved.getPayload());
            String eventId = root.get("event_id").asText();
            JsonNode payload = root.get("payload");

            assertThat(payload.get("hold_id").asText()).isEqualTo(HOLD_ID);
            assertThat(payload.get("correlation_id").asText()).isEqualTo(eventId);
        }

        @Test
        @DisplayName("OutboxBankHoldClient.releaseHold: fills correlationId and releaseReason matching contract")
        void releaseHoldOutboxSerializationMatchesContract() throws Exception {
            BankHoldReleaseRequestDto request = new BankHoldReleaseRequestDto(
                    null, HOLD_ID, BankHoldReleaseReason.PURCHASE_NOT_COMPLETED);
            SagaRouting routing = new SagaRouting(ORDER_ID, STUDENT_ID, TestOrganizations.ORG_A);

            outboxBankHoldClient.releaseHold(routing, request);

            ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
            verify(outboxEventRepository).save(captor.capture());
            OutboxEventEntity saved = captor.getValue();

            assertThat(saved.getEventType()).isEqualTo("HOLD_RELEASE_REQUESTED");

            String expectedFixture = withMarketOrganization(readContractFixture("hold-release-requested.json"));
            JSONAssert.assertEquals(
                    expectedFixture,
                    saved.getPayload(),
                    new CustomComparator(
                            JSONCompareMode.STRICT,
                            new Customization("event_id", (o1, o2) -> true),
                            new Customization("timestamp", (o1, o2) -> true),
                            new Customization("payload.correlation_id", (o1, o2) -> true)
                    )
            );

            JsonNode root = objectMapper.readTree(saved.getPayload());
            String eventId = root.get("event_id").asText();
            JsonNode payload = root.get("payload");

            assertThat(payload.get("hold_id").asText()).isEqualTo(HOLD_ID);
            assertThat(payload.get("correlation_id").asText()).isEqualTo(eventId);
            assertThat(payload.get("release_reason").asText()).isEqualTo("PURCHASE_NOT_COMPLETED");
        }

        @Test
        @DisplayName("OutboxBankHoldClient.increaseHold: sends hold_id and the new total, matching contract "
                + "(US-9472 T02)")
        void increaseHoldOutboxSerializationMatchesContract() throws Exception {
            BankHoldIncreaseRequestDto request = new BankHoldIncreaseRequestDto(HOLD_ID, new BigDecimal("250.00"));

            outboxBankHoldClient.increaseHold(SagaRouting.goalContribution(7L, STUDENT_ID, COURSE_ID, "goal-ref-1", TestOrganizations.ORG_A),
                    request);

            ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
            verify(outboxEventRepository).save(captor.capture());
            OutboxEventEntity saved = captor.getValue();

            assertThat(saved.getEventType()).isEqualTo("HOLD_INCREASE_REQUESTED");
            assertThat(saved.getAggregateType()).isEqualTo(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION);

            String expectedFixture = withMarketOrganization(readContractFixture("hold-increase-requested.json"));
            JSONAssert.assertEquals(
                    expectedFixture,
                    saved.getPayload(),
                    new CustomComparator(
                            JSONCompareMode.STRICT,
                            new Customization("event_id", (o1, o2) -> true),
                            new Customization("timestamp", (o1, o2) -> true)
                    )
            );
        }
    }

    @Nested
    @DisplayName("Real Event Handler: Processing Incoming Accounting Fixtures")
    class AccountingHoldEventHandlerTests {

        private SagaCorrelationService sagaCorrelationService;
        private OrderRepository orderRepository;
        private GoalContributionRepository goalContributionRepository;
        private AuctionBidRepository auctionBidRepository;
        private ProcessedEventService processedEventService;
        private OrderHoldService orderHoldService;
        private OrderConfirmationService orderConfirmationService;
        private OrderItemProvisionService orderItemProvisionService;
        private GoalHoldEventHandler goalHoldEventHandler;
        private GoalHoldExpiryExtensionHandler goalHoldExpiryExtensionHandler;
        private AuctionBidHoldEventHandler auctionBidHoldEventHandler;
        private AuctionLoserReleaseAnswerHandler loserReleaseAnswerHandler;
        private AuctionWinnerSettlementAnswerHandler winnerSettlementAnswerHandler;
        private AuctionLoserChargeAnswerHandler loserChargeAnswerHandler;
        private AccountingHoldEventHandler handler;

        @BeforeEach
        void setUpHandler() {
            sagaCorrelationService = mock(SagaCorrelationService.class);
            orderRepository = mock(OrderRepository.class);
            goalContributionRepository = mock(GoalContributionRepository.class);
            auctionBidRepository = mock(AuctionBidRepository.class);
            processedEventService = mock(ProcessedEventService.class);
            orderHoldService = mock(OrderHoldService.class);
            orderConfirmationService = mock(OrderConfirmationService.class);
            orderItemProvisionService = mock(OrderItemProvisionService.class);
            goalHoldEventHandler = mock(GoalHoldEventHandler.class);
            goalHoldExpiryExtensionHandler = mock(GoalHoldExpiryExtensionHandler.class);
            auctionBidHoldEventHandler = mock(AuctionBidHoldEventHandler.class);
            loserReleaseAnswerHandler = mock(AuctionLoserReleaseAnswerHandler.class);
            winnerSettlementAnswerHandler = mock(AuctionWinnerSettlementAnswerHandler.class);
            loserChargeAnswerHandler = mock(AuctionLoserChargeAnswerHandler.class);

            PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
            lenient().when(txManager.getTransaction(any(TransactionDefinition.class)))
                    .thenReturn(mock(TransactionStatus.class));
            TransactionTemplate transactionTemplate = new TransactionTemplate(txManager);

            when(processedEventService.markProcessed(any(), any(), any(UUID.class), any(String.class))).thenReturn(true);

            handler = new AccountingHoldEventHandler(
                    sagaCorrelationService,
                    orderRepository,
                    new HoldOwnerResolverImpl(orderRepository, goalContributionRepository, auctionBidRepository),
                    processedEventService,
                    orderHoldService,
                    orderConfirmationService,
                    orderItemProvisionService,
                    goalHoldEventHandler,
                    goalHoldExpiryExtensionHandler,
                    auctionBidHoldEventHandler,
                    loserReleaseAnswerHandler,
                    winnerSettlementAnswerHandler,
                    loserChargeAnswerHandler,
                    transactionTemplate
        );
        }

        @Test
        @DisplayName("HOLD_INCREASED fixture reaches the goal port with the new total (US-9472 T02)")
        void handleHoldIncreasedFixture() {
            String json = readContractFixture("hold-increased.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(
                            OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, 7L, "HOLD_INCREASE_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(goalHoldEventHandler).applyIncreaseResult(eq(7L), argThat(res ->
                    res instanceof BankHoldIncreaseResultDto.Increased i
                            && HOLD_ID.equals(i.holdId())
                            && i.totalAmount().compareTo(new BigDecimal("250.00")) == 0
            ));
            verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        }

        @Test
        @DisplayName("HOLD_REJECTED fixture answering an increase reaches the goal port as Rejected (US-9472 T02)")
        void handleHoldIncreaseRejectedFixture() {
            String json = readContractFixture("hold-rejected.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(
                            OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, 7L, "HOLD_INCREASE_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(goalHoldEventHandler).applyIncreaseResult(eq(7L), argThat(res ->
                    res instanceof BankHoldIncreaseResultDto.Rejected r
                            && "INSUFFICIENT_BALANCE".equals(r.reason())
            ));
            org.mockito.Mockito.verifyNoInteractions(orderHoldService, orderConfirmationService);
        }

        @Test
        @DisplayName("HOLD_CREATED fixture of an AUCTION_BID reaches the bid port as Granted (US-11436 T03)")
        void handleHoldCreatedFixtureForAuctionBid() {
            String json = readContractFixture("hold-created.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(
                            OutboxEventEntity.AGGREGATE_AUCTION_BID, 11L, "HOLD_CREATE_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(auctionBidHoldEventHandler).applyHoldResult(eq(11L), argThat(res ->
                    res instanceof BankHoldResultDto.Granted g
                            && HOLD_ID.equals(g.holdId())
                            && envelope.payload().correlationId().equals(g.correlationId())
            ));
            org.mockito.Mockito.verifyNoInteractions(orderHoldService, orderConfirmationService,
                    orderItemProvisionService, goalHoldEventHandler);
        }

        @Test
        @DisplayName("HOLD_CONFIRMED fixture of an AUCTION_BID reaches the loser charge with its correlation "
                + "(DEC-048)")
        void handleHoldConfirmedFixtureForLoserCharge() {
            String json = readContractFixture("hold-confirmed.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(
                            OutboxEventEntity.AGGREGATE_AUCTION_BID, 12L, "HOLD_CONFIRM_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(loserChargeAnswerHandler).applyHoldConfirmed(ORG_A, 12L, HOLD_ID, envelope.eventId(),
                    envelope.payload().correlationId());
            verify(auctionBidHoldEventHandler).applyConfirmResult(eq(ORG_A), eq(12L), argThat(res ->
                    res instanceof BankHoldConfirmResultDto.Confirmed c
                            && c.amountDebited().compareTo(new BigDecimal("150.00")) == 0));
            org.mockito.Mockito.verifyNoInteractions(orderConfirmationService, goalHoldEventHandler);
        }

        @Test
        @DisplayName("HOLD_REJECTED of an AUCTION_BID confirm reaches the loser charge with its reason (DEC-048)")
        void handleHoldRejectedConfirmForLoserCharge() {
            String json = """
                    {
                      "event_id": "%s",
                      "event_type": "HOLD_REJECTED",
                      "event_version": 1,
                      "timestamp": "2026-10-01T12:00:01Z",
                      "producer": "tema-08-accounting-service",
                      "payload": {
                        "correlation_id": "%s",
                        "hold_id": "hld-acc-001",
                        "reason": "HOLD_EXPIRED",
                        "message": "The hold expired"
                      }
                    }
                    """.formatted(FIXED_EVENT_ID, FIXED_CORRELATION_ID);
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(FIXED_CORRELATION_ID))
                    .thenReturn(new SagaCorrelationService.Correlation(
                            OutboxEventEntity.AGGREGATE_AUCTION_BID, 12L, "HOLD_CONFIRM_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(loserChargeAnswerHandler).applyConfirmRejected(ORG_A, 12L, envelope.eventId(),
                    FIXED_CORRELATION_ID, "HOLD_EXPIRED", "The hold expired");
            org.mockito.Mockito.verifyNoInteractions(orderConfirmationService, goalHoldEventHandler);
        }

        @Test
        @DisplayName("HOLD_CREATED fixture triggers applyHoldResult (Granted) and D2 hop to requestProvision")
        void handleHoldCreatedFixture() {
            String json = readContractFixture("hold-created.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(ORDER_ID, "HOLD_CREATE_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(orderHoldService).applyHoldResult(eq(ORDER_ID), argThat(res ->
                    res instanceof BankHoldResultDto.Granted g
                            && HOLD_ID.equals(g.holdId())
                            && envelope.payload().correlationId().equals(g.correlationId())
            ));
            verify(orderItemProvisionService).requestProvision(ORDER_ID);
        }

        @Test
        @DisplayName("HOLD_REJECTED fixture triggers applyHoldResult (Rejected) with INSUFFICIENT_BALANCE")
        void handleHoldRejectedFixture() {
            String json = readContractFixture("hold-rejected.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(ORDER_ID, "HOLD_CREATE_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(orderHoldService).applyHoldResult(eq(ORDER_ID), argThat(res ->
                    res instanceof BankHoldResultDto.Rejected r
                            && "INSUFFICIENT_BALANCE".equals(r.reason())
            ));
        }

        @ParameterizedTest(name = "HOLD_REJECTED with Accounting reason {0} delegates to applyHoldResult")
        @MethodSource("ar.edu.utn.frc.tup.p4.contracts.AccountingContractTest#accountingRejectionReasons")
        void handleAllTenAccountingRejectionReasons(String rejectionReason) {
            String json = """
                    {
                      "event_id": "%s",
                      "event_type": "HOLD_REJECTED",
                      "event_version": 1,
                      "timestamp": "2026-10-01T12:00:01Z",
                      "producer": "tema-08-accounting-service",
                      "payload": {
                        "correlation_id": "%s",
                        "hold_id": "hld-acc-001",
                        "reason": "%s",
                        "message": "Rejection caused by %s"
                      }
                    }
                    """.formatted(FIXED_EVENT_ID, FIXED_CORRELATION_ID, rejectionReason, rejectionReason);

            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(FIXED_CORRELATION_ID))
                    .thenReturn(new SagaCorrelationService.Correlation(ORDER_ID, "HOLD_CREATE_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(orderHoldService).applyHoldResult(eq(ORDER_ID), argThat(res ->
                    res instanceof BankHoldResultDto.Rejected r
                            && rejectionReason.equals(r.reason())
            ));
        }

        @Test
        @DisplayName("HOLD_CONFIRMED fixture triggers applyConfirmResult (Confirmed)")
        void handleHoldConfirmedFixture() {
            String json = readContractFixture("hold-confirmed.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(ORDER_ID, "HOLD_CONFIRM_REQUESTED", ORG_A));

            handler.handle(envelope);

            verify(orderConfirmationService).applyConfirmResult(eq(ORDER_ID), argThat(res ->
                    res instanceof BankHoldConfirmResultDto.Confirmed c
                            && c.amountDebited().compareTo(new BigDecimal("150.00")) == 0
            ));
        }

        @Test
        @DisplayName("HOLD_RELEASED fixture is acknowledged without error")
        void handleHoldReleasedFixture() {
            String json = readContractFixture("hold-released.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId()))
                    .thenReturn(new SagaCorrelationService.Correlation(ORDER_ID, "HOLD_RELEASE_REQUESTED", ORG_A));
            OrderEntity matchingOrder = new OrderEntity();
            matchingOrder.setId(ORDER_ID);
            matchingOrder.setHoldId(envelope.payload().holdId());
            when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, ORDER_ID)).thenReturn(Optional.of(matchingOrder));

            assertDoesNotThrow(() -> handler.handle(envelope));
            verify(orderHoldService).cancelReleasedHold(ORDER_ID);
            verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        }

        @Test
        @DisplayName("HOLD_RELEASED fixture with no correlationId resolves via holdId and cancels hold")
        void handleHoldReleasedFixtureViaHoldId() {
            String json = readContractFixture("hold-released.json");
            EventEnvelope<HoldEventDto> envelopeWithNoCorrelation = parseAccountingEvent(
                    json.replace("\"66666666-6666-6666-6666-666666666666\"", "null"), HoldEventDto.class);

            when(sagaCorrelationService.resolve(null)).thenReturn(null);
            OrderEntity orderEntity = new OrderEntity();
            orderEntity.setId(ORDER_ID);
            orderEntity.setOrganizationId(ORG_A);
            orderEntity.setHoldId(envelopeWithNoCorrelation.payload().holdId());
            when(orderRepository.findByHoldId(envelopeWithNoCorrelation.payload().holdId()))
                    .thenReturn(Optional.of(orderEntity));

            handler.handle(envelopeWithNoCorrelation);

            verify(orderHoldService).cancelReleasedHold(ORDER_ID);
            verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelopeWithNoCorrelation.eventId(), envelopeWithNoCorrelation.eventType());
        }

        @Test
        @DisplayName("HOLD_RELEASED fixture with no correlationId on a contribution hold reaches the goal port "
                + "(US-9472 T05, BDD 2)")
        void handleHoldReleasedFixtureViaContributionHoldId() {
            String json = readContractFixture("hold-released.json");
            EventEnvelope<HoldEventDto> envelopeWithNoCorrelation = parseAccountingEvent(
                    json.replace("\"66666666-6666-6666-6666-666666666666\"", "null"), HoldEventDto.class);
            String holdId = envelopeWithNoCorrelation.payload().holdId();

            when(sagaCorrelationService.resolve(null)).thenReturn(null);
            when(orderRepository.findByHoldId(holdId)).thenReturn(Optional.empty());
            when(goalContributionRepository.findByHoldId(holdId))
                    .thenReturn(Optional.of(GoalContributionEntity.builder().organizationId(TestOrganizations.ORG_A).id(7L).holdId(holdId).build()));

            handler.handle(envelopeWithNoCorrelation);

            verify(goalHoldEventHandler).applyHoldReleased(7L, holdId);
            verify(orderHoldService, never()).cancelReleasedHold(any());
            verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelopeWithNoCorrelation.eventId(), envelopeWithNoCorrelation.eventType());
        }

        @Test
        @DisplayName("HOLD_EXPIRED fixture with no correlationId on a bid hold reaches the bid port (US-11436 T04)")
        void handleHoldExpiredFixtureViaBidHoldId() {
            String json = readContractFixture("hold-expired.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);
            String holdId = envelope.payload().holdId();
            AuctionBidEntity bid = mock(AuctionBidEntity.class);
            when(bid.getId()).thenReturn(11L);
            when(bid.getOrganizationId()).thenReturn(ORG_A);

            when(sagaCorrelationService.resolve(envelope.payload().correlationId())).thenReturn(null);
            when(orderRepository.findByHoldId(holdId)).thenReturn(Optional.empty());
            when(goalContributionRepository.findByHoldId(holdId)).thenReturn(Optional.empty());
            when(auctionBidRepository.findByHoldId(holdId)).thenReturn(Optional.of(bid));

            handler.handle(envelope);

            verify(auctionBidHoldEventHandler).applyHoldExpired(11L, holdId);
            verify(orderHoldService, never()).applyHoldExpired(any());
            verify(goalHoldEventHandler, never()).applyHoldExpired(any(), any());
            verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        }

        @Test
        @DisplayName("HOLD_EXPIRED fixture with no correlationId resolves via holdId and expires hold")
        void handleHoldExpiredFixtureViaHoldId() {
            String json = readContractFixture("hold-expired.json");
            EventEnvelope<HoldEventDto> envelope = parseAccountingEvent(json, HoldEventDto.class);

            when(sagaCorrelationService.resolve(null)).thenReturn(null);
            OrderEntity orderEntity = new OrderEntity();
            orderEntity.setId(ORDER_ID);
            orderEntity.setOrganizationId(ORG_A);
            orderEntity.setHoldId(HOLD_ID);
            when(orderRepository.findByHoldId(HOLD_ID)).thenReturn(Optional.of(orderEntity));

            handler.handle(envelope);

            verify(orderHoldService).applyHoldExpired(ORDER_ID);
            verify(processedEventService).markProcessed(ORG_A, ProcessedEventService.CONSUMER_ACCOUNTING_EVENTS, envelope.eventId(), envelope.eventType());
        }
    }

    @Nested
    @DisplayName("US-13382 T04: ITEM_CONFIRMED icon behind market.events.item-confirmed.icon.enabled")
    class ItemConfirmedIconContractTests {

        private static final String FIXTURE = "item-confirmed.json";
        private static final Set<String> ICON_FIELDS = Set.of("icon_shape", "icon_variant");

        private OutboxEventRepository outboxEventRepository;
        private OutboxOrderEventPublisher publisher;

        @BeforeEach
        void setUpOutbox() {
            outboxEventRepository = mock(OutboxEventRepository.class);
            when(outboxEventRepository.save(any(OutboxEventEntity.class)))
                    .thenAnswer(inv -> inv.getArgument(0));
            publisher = new OutboxOrderEventPublisher(new OutboxWriter(outboxEventRepository, objectMapper));
            TransactionSynchronizationManager.setActualTransactionActive(true);
        }

        @AfterEach
        void tearDownOutbox() {
            TransactionSynchronizationManager.setActualTransactionActive(false);
        }

        private String savedJson() {
            ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
            verify(outboxEventRepository).save(captor.capture());
            return captor.getValue().getPayload();
        }

        private Set<String> payloadFields(String json) throws IOException {
            Set<String> names = new TreeSet<>();
            objectMapper.readTree(json).get("payload").fieldNames().forEachRemaining(names::add);
            return names;
        }

        private Set<String> fixtureFieldsWithoutIcon() throws IOException {
            Set<String> names = payloadFields(readContractFixture(FIXTURE));
            names.removeAll(ICON_FIELDS);
            return names;
        }

        private String fixtureWithoutIcon() throws IOException {
            JsonNode root = objectMapper.readTree(readContractFixture(FIXTURE));
            ((ObjectNode) root).put("organization_id", TestOrganizations.ORG_A.toString());
            ((ObjectNode) root.get("payload")).remove(ICON_FIELDS);
            return objectMapper.writeValueAsString(root);
        }

        private static CustomComparator ignoringIdAndTime() {
            return new CustomComparator(JSONCompareMode.STRICT,
                    new Customization("event_id", (o1, o2) -> true),
                    new Customization("timestamp", (o1, o2) -> true));
        }

        private void dispatchOrder(boolean iconEnabled) {
            OrderEntity order = OrderEntity.builder()
                    .id(ORDER_ID).organizationId(TestOrganizations.ORG_A).studentId(STUDENT_ID)
                    .courseId(COURSE_ID).offerId(1L)
                    .iconShape(3).iconVariant("amber").build();
            CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder()
                    .id(1L).organizationId(TestOrganizations.ORG_A).courseId(COURSE_ID)
                    .templateId("ITEM-PLACEHOLDER-1").itemType(ItemType.SHIELD)
                    .customName("Escudo de práctica").charges(3)
                    .applicableChallenges(ChallengeApplicability.PRACTICAL_ONLY).usableInExams(true)
                    .iconShape(1).iconVariant("azure").build();
            new ItemProvisionDispatcher(publisher, new MessagingProperties(),
                    new ItemConfirmedIconPolicy(iconEnabled)).dispatch(order, offer);
        }

        private void dispatchGoal(boolean iconEnabled) throws IOException {
            GoalEntity goal = GoalEntity.builder()
                    .id(31L).organizationId(TestOrganizations.ORG_A)
                    .goalRef(UUID.fromString("5d7c0b55-3f4e-4c1a-9e2d-7a8b9c0d1e2f"))
                    .courseId(COURSE_ID).benefitType(GoalBenefitType.ITEM).itemType(ItemType.SHIELD)
                    .itemName("Escudo del curso").status(GoalStatus.FUNDED)
                    .itemConfiguration(objectMapper.writeValueAsString(OfferConfigurationRequestDto.builder()
                            .charges(2).applicableChallenges(ChallengeApplicability.ALL).build()))
                    .iconShape(4).iconVariant("emerald").build();
            GoalContributionEntity contribution = GoalContributionEntity.builder()
                    .id(7L).organizationId(TestOrganizations.ORG_A).goalId(31L).studentId(STUDENT_ID)
                    .status(GoalContributionStatus.CHARGED)
                    .itemStatus(GoalItemDeliveryStatus.PENDING).build();
            new GoalItemDeliveryDispatcher(publisher, new MessagingProperties(), objectMapper,
                    new ItemConfirmedIconPolicy(iconEnabled))
                    .dispatch(goal, List.of(contribution), LocalDateTime.now());
        }

        private void dispatchAuction(boolean iconEnabled) {
            AuctionEntity auction = new AuctionEntity();
            ReflectionTestUtils.setField(auction, "id", UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10"));
            auction.setOrganizationId(TestOrganizations.ORG_A);
            auction.setCourseId(COURSE_ID);
            auction.setItemSnapshot(AuctionItemSnapshot.builder().templateId("TPL-1").itemName("Premio")
                    .itemType(ItemType.SHIELD).charges(3).applicableChallenges(ChallengeApplicability.ALL)
                    .iconShape(2).iconVariant("crimson").build());
            AuctionBidEntity bid = mock(AuctionBidEntity.class);
            lenient().when(bid.getId()).thenReturn(55L);
            lenient().when(bid.getHoldOrderId()).thenReturn(UUID.fromString("0f6b2f6e-2b0c-4a43-8a64-0c2d1f1f7a10"));
            lenient().when(bid.getStudentId()).thenReturn(STUDENT_ID);
            lenient().when(bid.getCourseId()).thenReturn(COURSE_ID);
            new AuctionItemDeliveryDispatcher(publisher, new MessagingProperties(),
                    new ItemConfirmedIconPolicy(iconEnabled)).dispatch(auction, bid);
        }

        @Test
        @DisplayName("Order, off: the outbox JSON is today's contract, without icon_shape nor icon_variant")
        void orderIconOff_matchesTodaysContract() throws Exception {
            dispatchOrder(false);

            JSONAssert.assertEquals(fixtureWithoutIcon(), savedJson(), ignoringIdAndTime());
        }

        @Test
        @DisplayName("Order, on: the outbox JSON is the canonical fixture, with the order's icon copy")
        void orderIconOn_matchesTheFixture() throws Exception {
            dispatchOrder(true);

            JSONAssert.assertEquals(withMarketOrganization(readContractFixture(FIXTURE)), savedJson(),
                    ignoringIdAndTime());
        }

        @Test
        @DisplayName("Goal, off: the payload has today's fields only")
        void goalIconOff_hasTodaysFields() throws Exception {
            dispatchGoal(false);

            assertThat(payloadFields(savedJson())).isEqualTo(fixtureFieldsWithoutIcon());
        }

        @Test
        @DisplayName("Goal, on: the payload has the fixture's fields and the goal's icon copy")
        void goalIconOn_sendsTheGoalIcon() throws Exception {
            dispatchGoal(true);

            String json = savedJson();
            assertThat(payloadFields(json)).isEqualTo(payloadFields(readContractFixture(FIXTURE)));
            JsonNode payload = objectMapper.readTree(json).get("payload");
            assertThat(payload.get("icon_shape").asInt()).isEqualTo(4);
            assertThat(payload.get("icon_variant").asText()).isEqualTo("emerald");
        }

        @Test
        @DisplayName("Auction, off: the payload has today's fields only")
        void auctionIconOff_hasTodaysFields() throws Exception {
            dispatchAuction(false);

            assertThat(payloadFields(savedJson())).isEqualTo(fixtureFieldsWithoutIcon());
        }

        @Test
        @DisplayName("Auction, on: the payload has the fixture's fields and the snapshot's icon")
        void auctionIconOn_sendsTheSnapshotIcon() throws Exception {
            dispatchAuction(true);

            String json = savedJson();
            assertThat(payloadFields(json)).isEqualTo(payloadFields(readContractFixture(FIXTURE)));
            JsonNode payload = objectMapper.readTree(json).get("payload");
            assertThat(payload.get("icon_shape").asInt()).isEqualTo(2);
            assertThat(payload.get("icon_variant").asText()).isEqualTo("crimson");
        }
    }

    @Nested
    @DisplayName("Contract Invariants and Negative Test Cases")
    class NegativeContractTests {

        @Test
        @DisplayName("Missing eventId throws MalformedEventException")
        void missingEventIdThrows() {
            String json = """
                    {
                      "event_type": "HOLD_CREATED",
                      "event_version": 1,
                      "timestamp": "2026-10-01T12:00:00Z",
                      "producer": "tema-08-accounting-service",
                      "payload": {"hold_id": "hld-1"}
                    }
                    """;
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("Non-UUID eventId throws MalformedEventException")
        void nonUuidEventIdThrows() {
            String json = """
                    {
                      "event_id": "not-a-uuid",
                      "event_type": "HOLD_CREATED",
                      "event_version": 1,
                      "timestamp": "2026-10-01T12:00:00Z",
                      "producer": "tema-08-accounting-service",
                      "payload": {"hold_id": "hld-1"}
                    }
                    """;
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("eventVersion < 1 throws MalformedEventException")
        void invalidEventVersionThrows() {
            String json = """
                    {
                      "event_id": "%s",
                      "event_type": "HOLD_CREATED",
                      "event_version": 0,
                      "timestamp": "2026-10-01T12:00:00Z",
                      "producer": "tema-08-accounting-service",
                      "payload": {"hold_id": "hld-1"}
                    }
                    """.formatted(FIXED_EVENT_ID);
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("Missing eventType throws MalformedEventException")
        void missingEventTypeThrows() {
            String json = """
                    {
                      "event_id": "%s",
                      "event_version": 1,
                      "timestamp": "2026-10-01T12:00:00Z",
                      "producer": "tema-08-accounting-service",
                      "payload": {"hold_id": "hld-1"}
                    }
                    """.formatted(FIXED_EVENT_ID);
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("Missing timestamp throws MalformedEventException")
        void missingTimestampThrows() {
            String json = """
                    {
                      "event_id": "%s",
                      "event_type": "HOLD_CREATED",
                      "event_version": 1,
                      "producer": "tema-08-accounting-service",
                      "payload": {"hold_id": "hld-1"}
                    }
                    """.formatted(FIXED_EVENT_ID);
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("Blank producer throws MalformedEventException")
        void blankProducerThrows() {
            String json = """
                    {
                      "event_id": "%s",
                      "event_type": "HOLD_CREATED",
                      "event_version": 1,
                      "timestamp": "2026-10-01T12:00:00Z",
                      "producer": "   ",
                      "payload": {"hold_id": "hld-1"}
                    }
                    """.formatted(FIXED_EVENT_ID);
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("Malformed JSON syntax throws MalformedEventException")
        void malformedJsonSyntaxThrows() {
            String json = "{ malformed json syntax";
            assertThrows(MalformedEventException.class, () -> sagaEventParser.parse(json, Object.class));
        }

        @Test
        @DisplayName("Serialization round-trip preserves canonical envelope structure")
        void serializationRoundTrip() {
            BankHoldRequestDto request = new BankHoldRequestDto(
                    ORDER_ID_STR,
                    STUDENT_ID,
                    COURSE_ID,
                    "DIRECT_PURCHASE",
                    BigDecimal.valueOf(150.00),
                    null
            );
            EventEnvelope<BankHoldRequestDto> original = EventEnvelope.of(
                    "HOLD_CREATE_REQUESTED",
                    "market-service",
                    request
            );

            assertDoesNotThrow(() -> {
                String serialized = objectMapper.writeValueAsString(original);
                EventEnvelope<BankHoldRequestDto> deserialized =
                        sagaEventParser.parse(serialized, BankHoldRequestDto.class);

                assertThat(deserialized.eventId()).isEqualTo(original.eventId());
                assertThat(deserialized.eventType()).isEqualTo("HOLD_CREATE_REQUESTED");
                assertThat(deserialized.eventVersion()).isEqualTo(1);
                assertThat(deserialized.producer()).isEqualTo("market-service");
                assertThat(deserialized.payload().orderId()).isEqualTo(request.orderId());
                assertThat(deserialized.payload().amount()).isEqualByComparingTo(request.amount());
            });
        }
    }
}
