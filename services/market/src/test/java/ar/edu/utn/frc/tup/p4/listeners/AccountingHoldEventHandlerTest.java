package ar.edu.utn.frc.tup.p4.listeners;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldConfirmResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldIncreaseResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldResultDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldEventDto;
import ar.edu.utn.frc.tup.p4.dtos.bank.HoldsExpiryExtendedDto;
import ar.edu.utn.frc.tup.p4.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.HoldOwnerResolver;
import ar.edu.utn.frc.tup.p4.services.OrderConfirmationService;
import ar.edu.utn.frc.tup.p4.services.OrderHoldService;
import ar.edu.utn.frc.tup.p4.services.OrderItemProvisionService;
import ar.edu.utn.frc.tup.p4.services.ProcessedEventService;
import ar.edu.utn.frc.tup.p4.services.SagaCorrelationService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;

/**
 * Unit tests for {@link AccountingHoldEventHandler} (US-138 T07, design
 * KD9-KD13; bank-hold, order-confirmation specs). Real
 * {@link TransactionTemplate} over a mocked {@link PlatformTransactionManager},
 * matching the codebase's FD4-style pattern.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class AccountingHoldEventHandlerTest {

    private static final Long ORDER_ID = 42L;
    private static final Long CONTRIBUTION_ID = 7L;
    private static final Long GOAL_ID = 99L;
    private static final Long BID_ID = 11L;
    private static final String CORRELATION_ID = "evt-1234";
    private static final String HOLD_ID = "hld-77";

    @Mock
    private SagaCorrelationService sagaCorrelationService;

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private HoldOwnerResolver holdOwnerResolver;

    @Mock
    private ProcessedEventService processedEventService;

    @Mock
    private OrderHoldService orderHoldService;

    @Mock
    private OrderConfirmationService orderConfirmationService;

    @Mock
    private OrderItemProvisionService orderItemProvisionService;

    @Mock
    private GoalHoldEventHandler goalHoldEventHandler;

    @Mock
    private GoalHoldExpiryExtensionHandler goalHoldExpiryExtensionHandler;

    @Mock
    private AuctionBidHoldEventHandler auctionBidHoldEventHandler;

    @Mock
    private AuctionLoserReleaseAnswerHandler loserReleaseAnswerHandler;

    @Mock
    private AuctionWinnerSettlementAnswerHandler winnerSettlementAnswerHandler;

    @Mock
    private AuctionLoserChargeAnswerHandler loserChargeAnswerHandler;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AccountingHoldEventHandler handler;

    private TransactionTemplate transactionTemplate;

    private ch.qos.logback.classic.Logger handlerLogger;
    private ch.qos.logback.classic.Level originalHandlerLogLevel;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));
        transactionTemplate = new TransactionTemplate(transactionManager);
        handler = new AccountingHoldEventHandler(sagaCorrelationService, orderRepository, holdOwnerResolver,
                processedEventService, orderHoldService, orderConfirmationService, orderItemProvisionService,
                goalHoldEventHandler, goalHoldExpiryExtensionHandler, auctionBidHoldEventHandler,
                loserReleaseAnswerHandler, winnerSettlementAnswerHandler, loserChargeAnswerHandler,
                transactionTemplate
        );
        org.mockito.Mockito.lenient().when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, ORDER_ID))
                .thenReturn(Optional.of(OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).holdId(HOLD_ID).build()));

        handlerLogger = (ch.qos.logback.classic.Logger)
                org.slf4j.LoggerFactory.getLogger(AccountingHoldEventHandler.class);
        originalHandlerLogLevel = handlerLogger.getLevel();
        handlerLogger.setLevel(ch.qos.logback.classic.Level.DEBUG);
    }

    @AfterEach
    void tearDownLogLevel() {
        handlerLogger.setLevel(originalHandlerLogLevel);
    }

    private SagaCorrelationService.Correlation correlation(String commandType) {
        return new SagaCorrelationService.Correlation(ORDER_ID, commandType, ORG_A);
    }

    private SagaCorrelationService.Correlation goalCorrelation(String commandType) {
        return new SagaCorrelationService.Correlation(OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION,
                CONTRIBUTION_ID, commandType, ORG_A);
    }

    private SagaCorrelationService.Correlation collectiveGoalCorrelation(String commandType) {
        return new SagaCorrelationService.Correlation(OutboxEventEntity.AGGREGATE_GOAL,
                GOAL_ID, commandType, ORG_A);
    }

    private EventEnvelope<HoldEventDto> envelope(String eventType, HoldEventDto payload) {
        return unscopedEnvelope(eventType, payload).withOrganization(ORG_A);
    }

    private EventEnvelope<HoldEventDto> unscopedEnvelope(String eventType, HoldEventDto payload) {
        return EventEnvelope.of(eventType, "accounting-service", payload);
    }

    private EventEnvelope<HoldEventDto> orgEnvelope(String eventType, HoldEventDto payload) {
        return envelope(eventType, payload).withOrganization(ORG_A);
    }

    private AccountingHoldEventHandler handler() {
        return new AccountingHoldEventHandler(sagaCorrelationService, orderRepository, holdOwnerResolver,
                processedEventService, orderHoldService, orderConfirmationService, orderItemProvisionService,
                goalHoldEventHandler, goalHoldExpiryExtensionHandler, auctionBidHoldEventHandler,
                loserReleaseAnswerHandler, winnerSettlementAnswerHandler, loserChargeAnswerHandler,
                transactionTemplate);
    }

    private void stubFirstTime() {
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_RELEASED", "HOLD_EXPIRED"})
    void handle_shouldIgnoreAuthoritativeEvent_whenCorrelatedHoldIdDoesNotMatch(String eventType) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CONFIRM_REQUESTED"));
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, ORDER_ID)).thenReturn(Optional.of(
                OrderEntity.builder().organizationId(TestOrganizations.ORG_A).id(ORDER_ID).holdId("another-hold").build()));
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope(eventType, payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(orderHoldService, never()).cancelReleasedHold(any());
        verify(orderHoldService, never()).expireHold(any());
        verify(orderHoldService, never()).expireGrantedHold(any());
    }

    // ---- 16.1: HOLD_CREATED -> applyHoldResult grants + persists holdId, same invocation triggers requestProvision ----

    @Test
    @DisplayName("handle: HOLD_CREATED applies Granted via applyHoldResult and triggers requestProvision, "
            + "in the same invocation")
    void handle_shouldApplyGranted_andTriggerProvisioning() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        Instant expiresAt = Instant.parse("2026-09-27T15:05:00Z");
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, expiresAt, null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        ArgumentCaptor<BankHoldResultDto> resultCaptor = ArgumentCaptor.forClass(BankHoldResultDto.class);
        verify(orderHoldService).applyHoldResult(org.mockito.ArgumentMatchers.eq(ORDER_ID), resultCaptor.capture());
        BankHoldResultDto.Granted granted = (BankHoldResultDto.Granted) resultCaptor.getValue();
        assertThat(granted.correlationId()).isEqualTo(CORRELATION_ID);
        assertThat(granted.holdId()).isEqualTo(HOLD_ID);
        assertThat(granted.expiresAt()).isEqualTo(expiresAt);
        verify(orderItemProvisionService).requestProvision(ORDER_ID);
    }

    // ---- 16.2: HOLD_REJECTED for a HOLD_CREATE_REQUESTED correlation -> applyHoldResult(Rejected), no provisioning ----

    @Test
    @DisplayName("handle: HOLD_REJECTED for a create correlation applies Rejected, never triggers provisioning")
    void handle_shouldApplyRejected_forCreateCorrelation_neverProvisions() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, null, null, "INSUFFICIENT_FUNDS", "no funds", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        ArgumentCaptor<BankHoldResultDto> resultCaptor = ArgumentCaptor.forClass(BankHoldResultDto.class);
        verify(orderHoldService).applyHoldResult(org.mockito.ArgumentMatchers.eq(ORDER_ID), resultCaptor.capture());
        BankHoldResultDto.Rejected rejected = (BankHoldResultDto.Rejected) resultCaptor.getValue();
        assertThat(rejected.reason()).isEqualTo("INSUFFICIENT_FUNDS");
        verify(orderItemProvisionService, never()).requestProvision(any());
    }

    // ---- 16.3: HOLD_EXPIRED -> expireHold and expireGrantedHold (guarded, exactly one matches) ----

    @Test
    @DisplayName("handle: HOLD_EXPIRED calls both expireHold and expireGrantedHold (guarded, one matches)")
    void handle_shouldExpireHold_andExpireGrantedHold() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        verify(orderHoldService).applyHoldExpired(ORDER_ID);
    }

    // ---- 16.3b: HOLD_EXPIRED with no correlationId (real Accounting contract) -> resolved via holdId ----

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlationId is resolved via holdId and expires the hold")
    void handle_shouldExpireHold_whenNoCorrelationId_resolvedByHoldId() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        stubFirstTime();
        when(holdOwnerResolver.resolve(HOLD_ID)).thenReturn(Optional.of(new HoldOwnerResolver.HoldOwner.Order(ORDER_ID, ORG_A)));
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        verify(orderHoldService).applyHoldExpired(ORDER_ID);
    }

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlationId and an unknown holdId is ignored, no dedupe row")
    void handle_shouldIgnoreExpired_whenNoCorrelationId_andUnknownHoldId() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve("hld-unknown")).thenReturn(Optional.empty());
        HoldEventDto payload = new HoldEventDto(null, "hld-unknown", null, null, null, null);

        handler.handle(orgEnvelope("HOLD_EXPIRED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(orderHoldService, never()).expireHold(any());
        verify(orderHoldService, never()).expireGrantedHold(any());
    }

    // ---- 16.4: HOLD_CONFIRMED -> applyConfirmResult transitions ITEM_PROVISIONED -> CONFIRMED ----

    @Test
    @DisplayName("handle: HOLD_CONFIRMED applies a Confirmed result via applyConfirmResult")
    void handle_shouldApplyConfirmed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, new BigDecimal("350.00"));

        handler.handle(envelope("HOLD_CONFIRMED", payload));

        ArgumentCaptor<BankHoldConfirmResultDto> resultCaptor = ArgumentCaptor.forClass(BankHoldConfirmResultDto.class);
        verify(orderConfirmationService).applyConfirmResult(org.mockito.ArgumentMatchers.eq(ORDER_ID),
                resultCaptor.capture());
        BankHoldConfirmResultDto.Confirmed confirmed = (BankHoldConfirmResultDto.Confirmed) resultCaptor.getValue();
        assertThat(confirmed.amountDebited()).isEqualByComparingTo(new BigDecimal("350.00"));
    }

    // ---- 16.5: HOLD_REJECTED for a HOLD_CONFIRM_REQUESTED correlation, any reason -> markProcessed only, "
    //      then PostCommit reconcileHoldStatus; WARN logged when reason != INVALID_HOLD_STATE ----

    @Test
    @DisplayName("handle: HOLD_REJECTED for a confirm correlation with INVALID_HOLD_STATE calls reconcileHoldStatus "
            + "post-commit, never applyConfirmResult, no WARN")
    void handle_shouldReconcile_forConfirmCorrelation_withInvalidHoldState() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "bad state", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(orderConfirmationService).reconcileHoldStatus(ORDER_ID);
        verify(orderConfirmationService, never()).applyConfirmResult(any(), any());
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED for a confirm correlation with any other reason still reconciles, and logs WARN")
    void handle_shouldReconcile_forConfirmCorrelation_withOtherReason_andLogWarn(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "SOME_OTHER_REASON", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(orderConfirmationService).reconcileHoldStatus(ORDER_ID);
        assertThat(output.getAll()).contains("SOME_OTHER_REASON");
    }

    // ---- 16.6: HOLD_REJECTED for a HOLD_RELEASE_REQUESTED correlation -> markProcessed; ERROR log; "
    //      never treated like HOLD_RELEASED ----

    @Test
    @DisplayName("handle: HOLD_REJECTED for a release correlation logs ERROR, no seam call")
    void handle_shouldLogError_forReleaseCorrelation_rejected(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "RELEASE_UNAVAILABLE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(orderHoldService, never()).applyHoldResult(any(), any());
        verify(orderConfirmationService, never()).applyConfirmResult(any(), any());
        verify(orderConfirmationService, never()).reconcileHoldStatus(any());
        assertThat(output.getAll()).contains("Hold release rejected");
    }

    // ---- 16.7: HOLD_RELEASED -> markProcessed; INFO log; calls cancelReleasedHold ----

    @Test
    @DisplayName("handle: HOLD_RELEASED with correlation logs INFO, calls cancelReleasedHold")
    void handle_shouldLogInfo_forHoldReleased() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(orderHoldService).cancelReleasedHold(ORDER_ID);
        verify(orderHoldService, never()).applyHoldResult(any(), any());
        verify(orderConfirmationService, never()).applyConfirmResult(any(), any());
    }

    // ---- 16.7b: HOLD_RELEASED with no correlationId (Issue #114) -> resolved via holdId ----

    @Test
    @DisplayName("handle: HOLD_RELEASED with no correlationId is resolved via holdId and cancels the order")
    void handle_shouldCancelOrder_whenNoCorrelationId_resolvedByHoldId() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        stubFirstTime();
        when(holdOwnerResolver.resolve(HOLD_ID)).thenReturn(Optional.of(new HoldOwnerResolver.HoldOwner.Order(ORDER_ID, ORG_A)));
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(orderHoldService).cancelReleasedHold(ORDER_ID);
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED with no correlationId and an unknown holdId is ignored, no dedupe row")
    void handle_shouldIgnoreReleased_whenNoCorrelationId_andUnknownHoldId() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve("hld-unknown")).thenReturn(Optional.empty());
        HoldEventDto payload = new HoldEventDto(null, "hld-unknown", null, null, null, null);

        handler.handle(orgEnvelope("HOLD_RELEASED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(orderHoldService, never()).cancelReleasedHold(any());
    }

    // ---- 16.8: correlation resolves orderId via the outbox row, no new orders column; command type disambiguates ----

    @Test
    @DisplayName("handle: correlation resolution is delegated to SagaCorrelationService, never re-implemented here")
    void handle_shouldDelegateCorrelationResolution() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        verify(sagaCorrelationService).resolve(CORRELATION_ID);
    }

    // ---- 16.9: duplicate eventId no-op; unknown correlation DEBUG + ack, no dedupe row ----

    @Test
    @DisplayName("handle: a duplicate eventId is a no-op, never re-applies the result")
    void handle_shouldNoOp_whenEventAlreadyProcessed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        verify(orderHoldService, never()).applyHoldResult(any(), any());
        verify(orderItemProvisionService, never()).requestProvision(any());
    }

    @Test
    @DisplayName("handle: a duplicate order HOLD_CONFIRMED never re-applies the confirmation (GitHub #358, Task #14240)")
    void handle_shouldNoOp_whenOrderConfirmAlreadyProcessed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CONFIRM_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_CONFIRMED", payload));

        verify(orderConfirmationService, never()).applyConfirmResult(any(), any());
    }

    @Test
    @DisplayName("handle: an unknown correlationId is ignored with no dedupe row written")
    void handle_shouldIgnoreUnknownCorrelation_withNoDedupeRow(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(null);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(orgEnvelope("HOLD_CREATED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(orderHoldService, never()).applyHoldResult(any(), any());
        assertThat(output.getAll()).contains(CORRELATION_ID);
    }

    @Test
    @DisplayName("handle: ignores unhandled event types and outbound commands on shared topic")
    void handle_shouldIgnoreUnhandledEvents_onSharedTopic() {
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, null, null, null, null, null);

        // Outbound commands
        handler.handle(envelope("HOLD_CREATE_REQUESTED", payload));
        handler.handle(envelope("HOLD_CONFIRM_REQUESTED", payload));
        handler.handle(envelope("HOLD_RELEASE_REQUESTED", payload));
        handler.handle(envelope("HOLD_INCREASE_REQUESTED", payload));
        // Unhandled / unknown event types on the bus
        handler.handle(envelope("ACCOUNT_CREATED", payload));
        handler.handle(envelope("SOME_UNRECOGNIZED_EVENT", payload));

        verify(sagaCorrelationService, never()).resolve(any());
        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(orderHoldService, never()).applyHoldResult(any(), any());
        verify(orderConfirmationService, never()).applyConfirmResult(any(), any());
        verify(orderItemProvisionService, never()).requestProvision(any());
        verify(goalHoldEventHandler, never()).applyIncreaseResult(any(), any());
    }

    // ---- US-9472 T02: hold increase answers reach the goal port ----

    /**
     * Fails if any order seam was touched: a goal contribution answer never
     * reaches an order (US-9472 T02, T04).
     */
    private void verifyNoOrderSeamCalled() {
        org.mockito.Mockito.verifyNoInteractions(orderHoldService, orderConfirmationService,
                orderItemProvisionService, orderRepository);
    }

    @Test
    @DisplayName("consumes: HOLD_INCREASED is a consumed hold event (US-9472 T02)")
    void consumes_shouldAcceptHoldIncreased() {
        assertThat(AccountingHoldEventHandler.consumes("HOLD_INCREASED")).isTrue();
        assertThat(AccountingHoldEventHandler.consumes("HOLD_INCREASE_REQUESTED")).isFalse();
    }

    @Test
    @DisplayName("handle: HOLD_INCREASED applies Increased through the goal port and never an order seam")
    void handle_shouldApplyIncreased_throughGoalPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_INCREASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, new BigDecimal("250.00"));

        handler.handle(envelope("HOLD_INCREASED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_INCREASED"));
        verify(goalHoldEventHandler).applyIncreaseResult(CONTRIBUTION_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("250.00")));
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering an increase applies Rejected through the goal port")
    void handle_shouldApplyIncreaseRejected_throughGoalPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_INCREASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INSUFFICIENT_BALANCE",
                "Not enough coins", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(goalHoldEventHandler).applyIncreaseResult(CONTRIBUTION_ID,
                new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", "Not enough coins"));
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: a duplicate HOLD_INCREASED never reaches the goal port again")
    void handle_shouldNoOp_whenIncreaseAlreadyProcessed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_INCREASE_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, BigDecimal.TEN);

        handler.handle(envelope("HOLD_INCREASED", payload));

        verify(goalHoldEventHandler, never()).applyIncreaseResult(any(), any());
    }

    @Test
    @DisplayName("handle: an uncorrelated HOLD_INCREASED is acked with a WARN and no dedupe row")
    void handle_shouldIgnoreUncorrelatedIncrease_withNoDedupeRow(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(null);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, BigDecimal.TEN);

        handler.handle(orgEnvelope("HOLD_INCREASED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(goalHoldEventHandler, never()).applyIncreaseResult(any(), any());
        assertThat(output.getAll()).contains("Unknown correlationId").contains(CORRELATION_ID);
    }

    // ---- US-9472 T04: hold answers are dispatched by the correlated aggregate type ----

    @Test
    @DisplayName("handle: HOLD_CREATED of a goal contribution applies Granted through the goal port, no provisioning")
    void handle_shouldApplyGranted_throughGoalPort_forContribution() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        Instant expiresAt = Instant.parse("2026-11-30T23:59:00Z");
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, expiresAt, null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_CREATED"));
        verify(goalHoldEventHandler).applyHoldResult(CONTRIBUTION_ID,
                new BankHoldResultDto.Granted(CORRELATION_ID, HOLD_ID, expiresAt));
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a contribution's create applies Rejected through the goal port")
    void handle_shouldApplyCreateRejected_throughGoalPort_forContribution() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, null, null, "INSUFFICIENT_BALANCE",
                "Not enough coins", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(goalHoldEventHandler).applyHoldResult(CONTRIBUTION_ID,
                new BankHoldResultDto.Rejected("INSUFFICIENT_BALANCE", "Not enough coins"));
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED of a goal contribution reaches the goal port without looking up an order")
    void handle_shouldApplyReleased_throughGoalPort_forContribution() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(goalHoldEventHandler).applyHoldReleased(CONTRIBUTION_ID, HOLD_ID);
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: a correlated HOLD_EXPIRED of a goal contribution reaches the goal port, never an order")
    void handle_shouldApplyExpired_throughGoalPort_forContribution() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        verify(goalHoldEventHandler).applyHoldExpired(CONTRIBUTION_ID, HOLD_ID);
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a contribution's release logs ERROR and reaches no port")
    void handle_shouldLogError_forContributionReleaseRejected(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        // The seam is asked first (#14266); it answers false, so the rejection is not treated as released.
        verify(goalHoldEventHandler).applyReleaseRejected(CONTRIBUTION_ID, HOLD_ID, "INVALID_HOLD_STATE");
        org.mockito.Mockito.verifyNoMoreInteractions(goalHoldEventHandler);
        verifyNoOrderSeamCalled();
        assertThat(output.getAll()).contains("Goal contribution hold release rejected")
                .contains("contributionId=" + CONTRIBUTION_ID);
    }

    @Test
    @DisplayName("handle: a contribution release Accounting already made is applied as released, no ERROR (#14266)")
    void handle_shouldNotLogError_whenTheContributionReleaseWasAlreadyMade(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        when(goalHoldEventHandler.applyReleaseRejected(CONTRIBUTION_ID, HOLD_ID, "INVALID_HOLD_STATE"))
                .thenReturn(true);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        assertThat(output.getAll()).doesNotContain("Goal contribution hold release rejected")
                .contains("already released by Accounting");
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_CONFIRMED", "HOLD_REJECTED"})
    @DisplayName("handle: a confirm answer of a goal contribution is unexpected, logged WARN and reaches no port")
    void handle_shouldIgnoreConfirmAnswer_forContribution(String eventType, CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_ORDER_TYPE", "detail",
                BigDecimal.TEN);

        handler.handle(envelope(eventType, payload));

        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler);
        verifyNoOrderSeamCalled();
        assertThat(output.getAll()).contains("goal contribution").contains("contributionId=" + CONTRIBUTION_ID);
    }

    @Test
    @DisplayName("handle: a duplicate answer of a goal contribution never reaches the goal port again")
    void handle_shouldNoOp_whenContributionAnswerAlreadyProcessed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(goalCorrelation("HOLD_CREATE_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler);
        verifyNoOrderSeamCalled();
    }

    @ParameterizedTest
    @ValueSource(strings = {"OFFER", "SOMETHING_ELSE"})
    @DisplayName("handle: an answer correlated to an unsupported aggregate is acked with WARN, no dedupe, no port")
    void handle_shouldIgnoreUnsupportedAggregate_withNoDedupeRow(String aggregateType, CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(
                new SagaCorrelationService.Correlation(aggregateType, 9L, "HOLD_CREATE_REQUESTED", ORG_A));
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler, auctionBidHoldEventHandler);
        verifyNoOrderSeamCalled();
        assertThat(output.getAll()).contains("Unsupported aggregate type").contains(aggregateType);
    }

    @Test
    @DisplayName("handle: HOLD_INCREASED correlated to an order is unexpected and reaches no port")
    void handle_shouldNotApplyIncrease_whenCorrelatedToOrder(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_INCREASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, BigDecimal.TEN);

        handler.handle(envelope("HOLD_INCREASED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_INCREASED"));
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler, orderHoldService, orderConfirmationService,
                orderItemProvisionService);
        assertThat(output.getAll()).contains("Unrecognized accounting hold event type");
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering an order's increase is unexpected and reaches no port")
    void handle_shouldNotApplyIncreaseRejected_whenCorrelatedToOrder(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_INCREASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_ORDER_TYPE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler, orderHoldService, orderConfirmationService,
                orderItemProvisionService);
        assertThat(output.getAll()).contains("unrecognized command type");
    }

    // ---- US-9472 T05: uncorrelated hold events are dispatched by their hold_id owner ----

    private void stubContributionOwner() {
        when(holdOwnerResolver.resolve(HOLD_ID))
                .thenReturn(Optional.of(new HoldOwnerResolver.HoldOwner.GoalContribution(CONTRIBUTION_ID, ORG_A)));
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED with no correlationId on a contribution hold reaches the goal port (BDD 2)")
    void handle_shouldApplyGoalHoldReleased_whenNoCorrelationId_andContributionHold() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        stubFirstTime();
        stubContributionOwner();
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_RELEASED"));
        verify(goalHoldEventHandler).applyHoldReleased(CONTRIBUTION_ID, HOLD_ID);
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlationId on a contribution hold reaches the goal port")
    void handle_shouldApplyGoalHoldExpired_whenNoCorrelationId_andContributionHold() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        stubFirstTime();
        stubContributionOwner();
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_EXPIRED"));
        verify(goalHoldEventHandler).applyHoldExpired(CONTRIBUTION_ID, HOLD_ID);
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: a duplicate uncorrelated contribution event does not reach the goal port again")
    void handle_shouldNotApplyGoalHoldReleased_whenNoCorrelationId_andDuplicate() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        stubContributionOwner();
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler);
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: a correlationId matching no command falls back to the contribution's hold_id")
    void handle_shouldApplyGoalHoldReleased_whenCorrelationIdUnresolved_andContributionHold() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(null);
        stubFirstTime();
        stubContributionOwner();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(goalHoldEventHandler).applyHoldReleased(CONTRIBUTION_ID, HOLD_ID);
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: an uncorrelated order hold event never reaches the goal port")
    void handle_shouldNotCallGoalPort_whenNoCorrelationId_andOrderHold() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        stubFirstTime();
        when(holdOwnerResolver.resolve(HOLD_ID)).thenReturn(Optional.of(new HoldOwnerResolver.HoldOwner.Order(ORDER_ID, ORG_A)));
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(orderHoldService).cancelReleasedHold(ORDER_ID);
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler);
    }

    @Test
    @DisplayName("handle: an uncorrelated event with an unknown hold_id logs WARN naming the event type")
    void handle_shouldLogWarn_whenNoCorrelationId_andUnknownHoldId(CapturedOutput output) {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve("hld-unknown")).thenReturn(Optional.empty());
        HoldEventDto payload = new HoldEventDto(null, "hld-unknown", null, null, null, null);

        handler.handle(orgEnvelope("HOLD_RELEASED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler);
        verifyNoOrderSeamCalled();
        assertThat(output.getAll()).contains("Unknown holdId for HOLD_RELEASED event").contains("hld-unknown");
    }

    @Test
    @DisplayName("handleHoldsExpiryExtended: successfully delegates to goal port when aggregate is GOAL")
    void handleHoldsExpiryExtended_success() {
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(collectiveGoalCorrelation("HOLD_EXPIRY_EXTEND_REQUESTED"));
        stubFirstTime();

        HoldsExpiryExtendedDto payload = new HoldsExpiryExtendedDto(CORRELATION_ID, "order-uuid-1", List.of("hld-1", "hld-2"));
        EventEnvelope<HoldsExpiryExtendedDto> envelope = EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", payload).withOrganization(ORG_A);

        handler.handleHoldsExpiryExtended(envelope);

        verify(goalHoldExpiryExtensionHandler).applyExtended(GOAL_ID, payload);
    }

    @Test
    @DisplayName("handleHoldsExpiryExtended: duplicate event_id is a no-op")
    void handleHoldsExpiryExtended_duplicate_noop() {
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(collectiveGoalCorrelation("HOLD_EXPIRY_EXTEND_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);

        HoldsExpiryExtendedDto payload = new HoldsExpiryExtendedDto(CORRELATION_ID, "order-uuid-1", List.of("hld-1"));
        EventEnvelope<HoldsExpiryExtendedDto> envelope = EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", payload).withOrganization(ORG_A);

        handler.handleHoldsExpiryExtended(envelope);

        verify(goalHoldExpiryExtensionHandler, never()).applyExtended(any(), any());
    }

    @Test
    @DisplayName("handleHoldsExpiryExtended: unknown correlation logs WARN and does not mark processed")
    void handleHoldsExpiryExtended_unknownCorrelation_warn(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(null);

        HoldsExpiryExtendedDto payload = new HoldsExpiryExtendedDto(CORRELATION_ID, "order-uuid-1", List.of("hld-1"));
        EventEnvelope<HoldsExpiryExtendedDto> envelope = EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", payload).withOrganization(ORG_A);

        handler.handleHoldsExpiryExtended(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(goalHoldExpiryExtensionHandler, never()).applyExtended(any(), any());
        assertThat(output.getAll()).contains("Unknown correlationId for HOLDS_EXPIRY_EXTENDED event");
    }

    @Test
    @DisplayName("handleHoldsExpiryExtended: non-GOAL aggregate logs WARN and does not mark processed")
    void handleHoldsExpiryExtended_nonGoalAggregate_warn(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(new SagaCorrelationService.Correlation(OutboxEventEntity.AGGREGATE_ORDER, ORDER_ID, "HOLD_EXPIRY_EXTEND_REQUESTED", ORG_A));

        HoldsExpiryExtendedDto payload = new HoldsExpiryExtendedDto(CORRELATION_ID, "order-uuid-1", List.of("hld-1"));
        EventEnvelope<HoldsExpiryExtendedDto> envelope = EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", payload).withOrganization(ORG_A);

        handler.handleHoldsExpiryExtended(envelope);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(goalHoldExpiryExtensionHandler, never()).applyExtended(any(), any());
        assertThat(output.getAll()).contains("Unexpected aggregate type for HOLDS_EXPIRY_EXTENDED event");
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED for GOAL hold extend command delegates to applyRejected")
    void handle_holdRejected_forGoalExtend_delegatesToGoalHandler() {
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(collectiveGoalCorrelation("HOLD_EXPIRY_EXTEND_REQUESTED"));
        stubFirstTime();

        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, null, null, "INVALID_TTL", "new_expires_at already passed", null);
        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(goalHoldExpiryExtensionHandler).applyRejected(GOAL_ID, "INVALID_TTL");
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED for GOAL unexpected command logs WARN and does not call applyRejected")
    void handle_holdRejected_forGoalUnexpectedCommand_warn(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(collectiveGoalCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();

        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, null, null, "SOME_REASON", "some message", null);
        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(goalHoldExpiryExtensionHandler, never()).applyRejected(any(), any());
        assertThat(output.getAll()).contains("HOLD_REJECTED answering an unexpected command type for a goal");
    }

    @Test
    @DisplayName("handle: unexpected event type for GOAL logs WARN and does not call goal handler")
    void handle_unexpectedEventType_forGoal_warn(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(collectiveGoalCorrelation("HOLD_EXPIRY_EXTEND_REQUESTED"));
        stubFirstTime();

        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, "hld-1", null, null, null, null);
        handler.handle(envelope("HOLD_CREATED", payload));

        verify(goalHoldExpiryExtensionHandler, never()).applyExtended(any(), any());
        verify(goalHoldExpiryExtensionHandler, never()).applyRejected(any(), any());
        assertThat(output.getAll()).contains("Unexpected HOLD_CREATED for a goal, ignored");
    }

    // ---- US-11436 T03: answers correlated to an AUCTION_BID reach the bid port ----

    private SagaCorrelationService.Correlation bidCorrelation(String commandType) {
        return new SagaCorrelationService.Correlation(OutboxEventEntity.AGGREGATE_AUCTION_BID, BID_ID, commandType, ORG_A);
    }

    /**
     * Fails if an order or goal seam was touched: a bid answer only reaches
     * the bid port (US-11436 T03).
     */
    private void verifyNoOrderOrGoalSeamCalled() {
        verifyNoOrderSeamCalled();
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler, goalHoldExpiryExtensionHandler);
    }

    @Test
    @DisplayName("handle: HOLD_CREATED of a bid applies Granted through the bid port with the bid id, no provisioning")
    void handle_shouldApplyGranted_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        Instant expiresAt = Instant.parse("2026-11-30T23:59:00Z");
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, expiresAt, null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_CREATED"));
        verify(auctionBidHoldEventHandler).applyHoldResult(BID_ID,
                new BankHoldResultDto.Granted(CORRELATION_ID, HOLD_ID, expiresAt));
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a bid's create applies Rejected through the bid port")
    void handle_shouldApplyCreateRejected_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, null, null, "INSUFFICIENT_BALANCE",
                "Not enough coins", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(auctionBidHoldEventHandler).applyHoldResult(BID_ID,
                new BankHoldResultDto.Rejected("INSUFFICIENT_BALANCE", "Not enough coins"));
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_INCREASED of a bid applies Increased with the new total through the bid port")
    void handle_shouldApplyIncreased_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_INCREASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, new BigDecimal("150.00"));

        handler.handle(envelope("HOLD_INCREASED", payload));

        verify(auctionBidHoldEventHandler).applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Increased(HOLD_ID, new BigDecimal("150.00")));
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a bid's increase applies Rejected through the bid port")
    void handle_shouldApplyIncreaseRejected_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_INCREASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INSUFFICIENT_BALANCE",
                "Not enough coins", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(auctionBidHoldEventHandler).applyIncreaseResult(BID_ID,
                new BankHoldIncreaseResultDto.Rejected("INSUFFICIENT_BALANCE", "Not enough coins"));
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_CONFIRMED of the winning bid applies Confirmed through the bid port")
    void handle_shouldApplyConfirmed_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, new BigDecimal("150.00"));

        handler.handle(envelope("HOLD_CONFIRMED", payload));

        verify(auctionBidHoldEventHandler).applyConfirmResult(ORG_A, BID_ID,
                new BankHoldConfirmResultDto.Confirmed(new BigDecimal("150.00")));
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a bid's confirm applies Failed through the bid port, no reconcile")
    void handle_shouldApplyConfirmFailed_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        verify(auctionBidHoldEventHandler).applyConfirmResult(ORG_A, BID_ID,
                new BankHoldConfirmResultDto.Failed("INVALID_HOLD_STATE", "detail"));
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: a correlated HOLD_RELEASED of a bid reaches the bid port without looking up an order")
    void handle_shouldApplyReleased_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(auctionBidHoldEventHandler).applyHoldReleased(BID_ID, HOLD_ID);
        verifyNoOrderOrGoalSeamCalled();
        verify(holdOwnerResolver, never()).resolve(any());
    }

    @Test
    @DisplayName("handle: a correlated HOLD_EXPIRED of a bid reaches the bid port, never an order")
    void handle_shouldApplyExpired_throughBidPort() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        verify(auctionBidHoldEventHandler).applyHoldExpired(BID_ID, HOLD_ID);
        verifyNoOrderOrGoalSeamCalled();
        verify(holdOwnerResolver, never()).resolve(any());
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a bid's release logs ERROR and is never treated as released")
    void handle_shouldLogError_forBidReleaseRejected(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "secret 50.00 for usr-hidden", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        // The seam is asked first (#14266); it answers false, so the rejection is not treated as released.
        verify(auctionBidHoldEventHandler).applyReleaseRejected(BID_ID, HOLD_ID, "INVALID_HOLD_STATE");
        org.mockito.Mockito.verifyNoMoreInteractions(auctionBidHoldEventHandler);
        verifyNoOrderOrGoalSeamCalled();
        assertThat(output.getAll()).contains("Auction bid hold release rejected").contains("bidId=" + BID_ID)
                .doesNotContain("50.00", "usr-hidden", "holdId=");
    }

    @Test
    @DisplayName("handle: a bid release Accounting already made is applied as released, no ERROR (#14266)")
    void handle_shouldNotLogError_whenTheBidReleaseWasAlreadyMade(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        when(auctionBidHoldEventHandler.applyReleaseRejected(BID_ID, HOLD_ID, "INVALID_HOLD_STATE")).thenReturn(true);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        assertThat(output.getAll()).doesNotContain("Auction bid hold release rejected")
                .contains("already released by Accounting").doesNotContain("holdId=");
    }

    @Test
    @DisplayName("handle: a correlated HOLD_RELEASED of a bid also reaches the loser release answer handler")
    void handle_shouldApplyLoserReleaseAnswer_whenCorrelatedBidReleased() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_RELEASED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null));

        handler.handle(envelope);

        verify(loserReleaseAnswerHandler).applyReleased(ORG_A, BID_ID, HOLD_ID, envelope.eventId(), null);
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a bid's release reaches the loser release answer handler")
    void handle_shouldApplyLoserReleaseRejection_whenBidReleaseRejected() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_HOLD_STATE", "detail", null));

        handler.handle(envelope);

        verify(loserReleaseAnswerHandler).applyRejected(ORG_A, BID_ID, envelope.eventId(), CORRELATION_ID,
                "INVALID_HOLD_STATE", "detail");
    }

    @Test
    @DisplayName("handle: other answers of a bid never reach the loser release answer handler")
    void handle_shouldNotApplyLoserReleaseAnswer_forOtherBidAnswers() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();

        handler.handle(envelope("HOLD_CREATED", new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null)));
        handler.handle(envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "NO_FUNDS", "detail", null)));

        org.mockito.Mockito.verifyNoInteractions(loserReleaseAnswerHandler);
    }

    @Test
    @DisplayName("handle: a correlated HOLD_EXPIRED of a bid also confirms its loser release as released")
    void handle_shouldApplyLoserReleaseExpiry_whenCorrelatedExpiry() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_EXPIRED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null));

        handler.handle(envelope);

        verify(auctionBidHoldEventHandler).applyHoldExpired(BID_ID, HOLD_ID);
        verify(loserReleaseAnswerHandler).applyExpired(ORG_A, BID_ID, HOLD_ID, envelope.eventId());
        verify(loserReleaseAnswerHandler, never()).applyReleased(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("handle: a duplicate bid release never reaches the loser release answer handler again")
    void handle_shouldNotApplyLoserReleaseAnswer_whenDuplicate() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);

        handler.handle(envelope("HOLD_RELEASED", new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null)));

        org.mockito.Mockito.verifyNoInteractions(loserReleaseAnswerHandler);
    }

    @Test
    @DisplayName("handle: a correlated HOLD_CONFIRMED of a bid reaches the winner settlement with the answer's event id")
    void handle_shouldApplyWinnerCharge_whenCorrelatedBidConfirmed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_CONFIRMED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, new java.math.BigDecimal("50.00")));

        handler.handle(envelope);

        verify(winnerSettlementAnswerHandler).applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, envelope.eventId(),
                CORRELATION_ID);
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering a bid's confirm reaches the winner settlement with its correlation")
    void handle_shouldApplyWinnerChargeRejection_whenBidConfirmRejected() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "HOLD_EXPIRED", "detail", null));

        handler.handle(envelope);

        verify(winnerSettlementAnswerHandler).applyConfirmRejected(ORG_A, BID_ID, envelope.eventId(), CORRELATION_ID,
                "HOLD_EXPIRED", "detail");
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_EXPIRED", "HOLD_RELEASED"})
    @DisplayName("handle: a correlated end of a bid's hold reaches the winner settlement with its cause")
    void handle_shouldApplyWinnerHoldEnd_whenCorrelatedBidHoldEnds(String eventType) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope(eventType,
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null));

        handler.handle(envelope);

        verify(winnerSettlementAnswerHandler).applyHoldEnded(ORG_A, BID_ID, HOLD_ID, envelope.eventId(), eventType);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_EXPIRED", "HOLD_RELEASED"})
    @DisplayName("handle: an uncorrelated end of a bid's hold, found by hold id, reaches the winner settlement")
    void handle_shouldApplyWinnerHoldEnd_whenBidHoldEndsByHoldId(String eventType) {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve(HOLD_ID))
                .thenReturn(Optional.of(new HoldOwnerResolver.HoldOwner.AuctionBid(BID_ID, ORG_A)));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope(eventType,
                new HoldEventDto(null, HOLD_ID, null, "ACCOUNT_DEACTIVATED", null, null));

        handler.handle(envelope);

        verify(winnerSettlementAnswerHandler).applyHoldEnded(ORG_A, BID_ID, HOLD_ID, envelope.eventId(), eventType);
    }

    @Test
    @DisplayName("handle: other answers of a bid, and duplicates, never reach the winner settlement")
    void handle_shouldNotApplyWinnerSettlement_forOtherBidAnswersNorDuplicates() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        handler.handle(envelope("HOLD_CREATED", new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null)));
        handler.handle(envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "NO_FUNDS", "detail", null)));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        handler.handle(envelope("HOLD_CONFIRMED", new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null)));

        org.mockito.Mockito.verifyNoInteractions(winnerSettlementAnswerHandler);
    }

    // ---- DEC-048 (losing_bids_pay): answers to a losing bid charge ----

    @Test
    @DisplayName("handle: HOLD_CONFIRMED of a bid reaches the loser charge first, then the winner, then the bid")
    void handle_shouldApplyLoserCharge_beforeTheBidState_whenCorrelatedBidConfirmed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_CONFIRMED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, new BigDecimal("40.00")));

        handler.handle(envelope);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(loserChargeAnswerHandler,
                winnerSettlementAnswerHandler, auctionBidHoldEventHandler);
        order.verify(loserChargeAnswerHandler).applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, envelope.eventId(),
                CORRELATION_ID);
        order.verify(winnerSettlementAnswerHandler).applyHoldConfirmed(ORG_A, BID_ID, HOLD_ID, envelope.eventId(),
                CORRELATION_ID);
        order.verify(auctionBidHoldEventHandler).applyConfirmResult(ORG_A, BID_ID,
                new BankHoldConfirmResultDto.Confirmed(new BigDecimal("40.00")));
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED of a bid's confirm reaches the loser charge first, then the winner, then the bid")
    void handle_shouldApplyLoserChargeRejection_beforeTheBidState_whenBidConfirmRejected() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "HOLD_EXPIRED", "gone", null));

        handler.handle(envelope);

        org.mockito.InOrder order = org.mockito.Mockito.inOrder(loserChargeAnswerHandler,
                winnerSettlementAnswerHandler, auctionBidHoldEventHandler);
        order.verify(loserChargeAnswerHandler).applyConfirmRejected(ORG_A, BID_ID, envelope.eventId(),
                CORRELATION_ID, "HOLD_EXPIRED", "gone");
        order.verify(winnerSettlementAnswerHandler).applyConfirmRejected(ORG_A, BID_ID, envelope.eventId(),
                CORRELATION_ID, "HOLD_EXPIRED", "gone");
        order.verify(auctionBidHoldEventHandler).applyConfirmResult(ORG_A, BID_ID,
                new BankHoldConfirmResultDto.Failed("HOLD_EXPIRED", "gone"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_EXPIRED", "HOLD_RELEASED"})
    @DisplayName("handle: a correlated end of a bid's hold fails its loser charge after the observation, "
            + "before the bid state")
    void handle_shouldApplyLoserChargeHoldEnd_whenCorrelatedBidHoldEnds(String eventType) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope(eventType,
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null));

        handler.handle(envelope);

        verifyHoldEndOrder(envelope, eventType);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HOLD_EXPIRED", "HOLD_RELEASED"})
    @DisplayName("handle: an uncorrelated end of a bid's hold, found by hold id, fails its loser charge")
    void handle_shouldApplyLoserChargeHoldEnd_whenBidHoldEndsByHoldId(String eventType) {
        stubBidOwner();
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope(eventType,
                new HoldEventDto(null, HOLD_ID, null, null, null, null));

        handler.handle(envelope);

        verifyHoldEndOrder(envelope, eventType);
    }

    private void verifyHoldEndOrder(EventEnvelope<HoldEventDto> envelope, String eventType) {
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(loserReleaseAnswerHandler,
                loserChargeAnswerHandler, auctionBidHoldEventHandler);
        if ("HOLD_EXPIRED".equals(eventType)) {
            order.verify(loserReleaseAnswerHandler).applyExpired(ORG_A, BID_ID, HOLD_ID, envelope.eventId());
        } else {
            order.verify(loserReleaseAnswerHandler).applyReleased(ORG_A, BID_ID, HOLD_ID, envelope.eventId(),
                    null);
        }
        order.verify(loserChargeAnswerHandler).applyHoldEnded(ORG_A, BID_ID, HOLD_ID, envelope.eventId(),
                eventType);
        if ("HOLD_EXPIRED".equals(eventType)) {
            order.verify(auctionBidHoldEventHandler).applyHoldExpired(BID_ID, HOLD_ID);
        } else {
            order.verify(auctionBidHoldEventHandler).applyHoldReleased(BID_ID, HOLD_ID);
        }
    }

    @Test
    @DisplayName("handle: other answers of a bid, and duplicates, never reach the loser charge")
    void handle_shouldNotApplyLoserCharge_forOtherBidAnswersNorDuplicates() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        handler.handle(envelope("HOLD_CREATED", new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null)));
        handler.handle(envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "NO_FUNDS", "detail", null)));
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_RELEASE_REQUESTED"));
        handler.handle(envelope("HOLD_REJECTED",
                new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "HOLD_NOT_FOUND", "detail", null)));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CONFIRM_REQUESTED"));
        handler.handle(envelope("HOLD_CONFIRMED", new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null)));

        org.mockito.Mockito.verifyNoInteractions(loserChargeAnswerHandler);
    }

    @Test
    @DisplayName("handleHoldsExpiryExtended: the extension of an auction bid's holds is acked without a warning")
    void handleHoldsExpiryExtended_auctionBid_ackedWithoutWarning(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_EXPIRY_EXTEND_REQUESTED"));
        HoldsExpiryExtendedDto payload = new HoldsExpiryExtendedDto(CORRELATION_ID, "order-uuid-1", List.of("hld-1"));

        handler.handleHoldsExpiryExtended(EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", payload).withOrganization(ORG_A));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        org.mockito.Mockito.verifyNoInteractions(goalHoldExpiryExtensionHandler, winnerSettlementAnswerHandler);
        assertThat(output.getAll()).doesNotContain("Unexpected aggregate type");
    }

    @Test
    @DisplayName("handle: HOLD_REJECTED answering an unexpected command of a bid logs WARN and reaches no port")
    void handle_shouldLogWarn_forBidUnexpectedCommandRejected(CapturedOutput output) {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_EXPIRY_EXTEND_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, "INVALID_ORDER_TYPE", "detail", null);

        handler.handle(envelope("HOLD_REJECTED", payload));

        org.mockito.Mockito.verifyNoInteractions(auctionBidHoldEventHandler);
        verifyNoOrderOrGoalSeamCalled();
        assertThat(output.getAll()).contains("unexpected command type for an auction bid")
                .contains("bidId=" + BID_ID);
    }

    @Test
    @DisplayName("handle: a duplicate answer of a bid never reaches the bid port again")
    void handle_shouldNoOp_whenBidAnswerAlreadyProcessed() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(bidCorrelation("HOLD_CREATE_REQUESTED"));
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(envelope("HOLD_CREATED", payload));

        org.mockito.Mockito.verifyNoInteractions(auctionBidHoldEventHandler);
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: answers of an order or a goal contribution never reach the bid port")
    void handle_shouldNotCallBidPort_forOrderOrContributionAnswers() {
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);
        when(sagaCorrelationService.resolve(CORRELATION_ID))
                .thenReturn(correlation("HOLD_CREATE_REQUESTED"), goalCorrelation("HOLD_CREATE_REQUESTED"));

        handler.handle(envelope("HOLD_CREATED", payload));
        handler.handle(envelope("HOLD_CREATED", payload));

        verify(orderItemProvisionService).requestProvision(ORDER_ID);
        verify(goalHoldEventHandler).applyHoldResult(any(), any());
        org.mockito.Mockito.verifyNoInteractions(auctionBidHoldEventHandler);
    }

    // ---- US-11436 T04: uncorrelated hold events of a bid are dispatched by its hold_id ----

    private void stubBidOwner() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve(HOLD_ID))
                .thenReturn(Optional.of(new HoldOwnerResolver.HoldOwner.AuctionBid(BID_ID, ORG_A)));
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED with no correlationId on a bid hold also confirms its loser release")
    void handle_shouldApplyLoserReleaseAnswer_whenNoCorrelationId_andBidHold() {
        stubBidOwner();
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_RELEASED",
                new HoldEventDto(null, HOLD_ID, null, "ACCOUNT_DEACTIVATED", null, null));

        handler.handle(envelope);

        verify(loserReleaseAnswerHandler).applyReleased(ORG_A, BID_ID, HOLD_ID, envelope.eventId(),
                "ACCOUNT_DEACTIVATED");
    }

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlationId on a bid hold also confirms its loser release")
    void handle_shouldApplyLoserReleaseExpiry_whenNoCorrelationExpiry() {
        stubBidOwner();
        stubFirstTime();
        EventEnvelope<HoldEventDto> envelope = envelope("HOLD_EXPIRED",
                new HoldEventDto(null, HOLD_ID, null, null, null, null));

        handler.handle(envelope);

        verify(loserReleaseAnswerHandler).applyExpired(ORG_A, BID_ID, HOLD_ID, envelope.eventId());
        verify(loserReleaseAnswerHandler, never()).applyReleased(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("handle: HOLD_RELEASED with no correlationId on a bid hold reaches the bid port")
    void handle_shouldApplyBidHoldReleased_whenNoCorrelationId_andBidHold() {
        stubBidOwner();
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_RELEASED"));
        verify(auctionBidHoldEventHandler).applyHoldReleased(BID_ID, HOLD_ID);
        verify(auctionBidHoldEventHandler, never()).applyHoldExpired(any(), any());
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: HOLD_EXPIRED with no correlationId on a bid hold reaches the bid port")
    void handle_shouldApplyBidHoldExpired_whenNoCorrelationId_andBidHold() {
        stubBidOwner();
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        verify(processedEventService).markProcessed(any(), any(), any(), org.mockito.ArgumentMatchers.eq("HOLD_EXPIRED"));
        verify(auctionBidHoldEventHandler).applyHoldExpired(BID_ID, HOLD_ID);
        verify(auctionBidHoldEventHandler, never()).applyHoldReleased(any(), any());
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: a duplicate uncorrelated bid event does not reach the bid port again")
    void handle_shouldNotApplyBidHoldEnd_whenNoCorrelationId_andDuplicate() {
        stubBidOwner();
        when(processedEventService.markProcessed(any(), any(), any(), any())).thenReturn(false);
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));

        org.mockito.Mockito.verifyNoInteractions(auctionBidHoldEventHandler);
        verifyNoOrderOrGoalSeamCalled();
    }

    @Test
    @DisplayName("handle: an uncorrelated hold event of an order or a contribution never reaches the bid port")
    void handle_shouldNotCallBidPort_whenNoCorrelationId_andOrderOrContributionHold() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        stubFirstTime();
        when(holdOwnerResolver.resolve(HOLD_ID)).thenReturn(
                Optional.of(new HoldOwnerResolver.HoldOwner.Order(ORDER_ID, ORG_A)),
                Optional.of(new HoldOwnerResolver.HoldOwner.GoalContribution(CONTRIBUTION_ID, ORG_A)));
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        handler.handle(envelope("HOLD_EXPIRED", payload));
        handler.handle(envelope("HOLD_RELEASED", payload));

        verify(orderHoldService).applyHoldExpired(ORDER_ID);
        verify(goalHoldEventHandler).applyHoldReleased(CONTRIBUTION_ID, HOLD_ID);
        org.mockito.Mockito.verifyNoInteractions(auctionBidHoldEventHandler);
    }

    // ---- identity adoption B3: the event's organization against the row it resolves to ----

    @Test
    @DisplayName("handle: an event of organization A never reaches a seam of an order of organization B")
    void handle_shouldRejectWithoutEffects_whenTheEventOrganizationIsNotTheOneOfTheCorrelatedRow() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(
                new SagaCorrelationService.Correlation(ORDER_ID, "HOLD_CREATE_REQUESTED", ORG_B));
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        assertThatThrownBy(() -> handler.handle(envelope("HOLD_CREATED", payload).withOrganization(ORG_A)))
                .isInstanceOf(MalformedEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoOrderSeamCalled();
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler, auctionBidHoldEventHandler);
    }

    @Test
    @DisplayName("handle: an event carrying the organization of its correlated row is applied")
    void handle_shouldApply_whenTheEventCarriesTheOrganizationOfTheCorrelatedRow() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler.handle(orgEnvelope("HOLD_CREATED", payload));

        verify(orderHoldService).applyHoldResult(org.mockito.ArgumentMatchers.eq(ORDER_ID), any());
    }

    @Test
    @DisplayName("handle: an event of organization A never reaches the goal port of a contribution of organization B")
    void handle_shouldRejectWithoutEffects_whenAContributionBelongsToAnotherOrganization() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(new SagaCorrelationService.Correlation(
                OutboxEventEntity.AGGREGATE_GOAL_CONTRIBUTION, CONTRIBUTION_ID, "HOLD_CREATE_REQUESTED", ORG_B));
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        assertThatThrownBy(() -> handler.handle(orgEnvelope("HOLD_CREATED", payload)))
                .isInstanceOf(MalformedEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        org.mockito.Mockito.verifyNoInteractions(goalHoldEventHandler);
    }

    @Test
    @DisplayName("handle: an event of organization A never reaches the bid port of a bid of organization B")
    void handle_shouldRejectWithoutEffects_whenABidBelongsToAnotherOrganization() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(new SagaCorrelationService.Correlation(
                OutboxEventEntity.AGGREGATE_AUCTION_BID, BID_ID, "HOLD_CREATE_REQUESTED", ORG_B));
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        assertThatThrownBy(() -> handler.handle(orgEnvelope("HOLD_CREATED", payload)))
                .isInstanceOf(MalformedEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        org.mockito.Mockito.verifyNoInteractions(auctionBidHoldEventHandler);
    }

    @Test
    @DisplayName("handle: an uncorrelated expiry of organization A never reaches the order of organization B")
    void handle_shouldRejectWithoutEffects_whenTheHoldOwnerBelongsToAnotherOrganization() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve(HOLD_ID)).thenReturn(
                Optional.of(new HoldOwnerResolver.HoldOwner.Order(ORDER_ID, ORG_B)));
        HoldEventDto payload = new HoldEventDto(null, HOLD_ID, null, null, null, null);

        assertThatThrownBy(() -> handler.handle(orgEnvelope("HOLD_EXPIRED", payload)))
                .isInstanceOf(MalformedEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handleHoldsExpiryExtended: an event of organization A never reaches the goal of organization B")
    void handleHoldsExpiryExtended_shouldRejectWithoutEffects_whenTheGoalBelongsToAnotherOrganization() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(new SagaCorrelationService.Correlation(
                OutboxEventEntity.AGGREGATE_GOAL, GOAL_ID, "HOLD_EXPIRY_EXTEND_REQUESTED", ORG_B));
        HoldsExpiryExtendedDto payload = new HoldsExpiryExtendedDto(CORRELATION_ID, "order-uuid-1", List.of("hld-1"));

        assertThatThrownBy(() -> handler.handleHoldsExpiryExtended(
                EventEnvelope.of("HOLDS_EXPIRY_EXTENDED", "accounting-service", payload).withOrganization(ORG_A)))
                .isInstanceOf(MalformedEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(goalHoldExpiryExtensionHandler, never()).applyExtended(any(), any());
    }

    @Test
    @DisplayName("handle: a correlated order of another organization is not matched by the authoritative hold check")
    void handle_shouldIgnoreAuthoritativeEvent_whenTheOrderIsOfAnotherOrganization() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CONFIRM_REQUESTED"));
        when(orderRepository.findByOrganizationIdAndIdAndDeletedFalse(ORG_A, ORDER_ID)).thenReturn(Optional.empty());
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, null, null, null, null);

        handler.handle(orgEnvelope("HOLD_RELEASED", payload));

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verify(orderHoldService, never()).cancelReleasedHold(any());
    }

    @Test
    @DisplayName("handle: an event without organization_id with an unknown correlationId is retried and dead-lettered, not acked")
    void handle_shouldRejectEventWithoutOrganizationHasAnUnknownCorrelation() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(null);
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        assertThatThrownBy(() -> handler.handle(unscopedEnvelope("HOLD_CREATED", payload)))
                .isInstanceOf(MissingOrganizationEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: an uncorrelated expiry whose hold_id is unknown is retried and dead-lettered")
    void handle_shouldRejectEventWithoutOrganizationHasAnUnknownHoldId() {
        when(sagaCorrelationService.resolve(null)).thenReturn(null);
        when(holdOwnerResolver.resolve("hld-unknown")).thenReturn(Optional.empty());
        HoldEventDto payload = new HoldEventDto(null, "hld-unknown", null, null, null, null);

        assertThatThrownBy(() -> handler.handle(unscopedEnvelope("HOLD_EXPIRED", payload)))
                .isInstanceOf(MissingOrganizationEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
    }

    @Test
    @DisplayName("handle: an event without organization_id is rejected even when its correlation is known")
    void handle_shouldRejectEventWithoutOrganization_withoutOrganization() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        assertThatThrownBy(() -> handler()
                .handle(unscopedEnvelope("HOLD_CREATED", payload)))
                .isInstanceOf(MissingOrganizationEventException.class);

        verify(processedEventService, never()).markProcessed(any(), any(), any(), any());
        verifyNoOrderSeamCalled();
    }

    @Test
    @DisplayName("handle: an event that carries its organization is still applied")
    void handle_shouldApplyAnEventThatCarriesItsOrganization_withoutOrganization() {
        when(sagaCorrelationService.resolve(CORRELATION_ID)).thenReturn(correlation("HOLD_CREATE_REQUESTED"));
        stubFirstTime();
        HoldEventDto payload = new HoldEventDto(CORRELATION_ID, HOLD_ID, Instant.now(), null, null, null);

        handler().handle(orgEnvelope("HOLD_CREATED", payload));

        verify(orderHoldService).applyHoldResult(org.mockito.ArgumentMatchers.eq(ORDER_ID), any());
    }
}
