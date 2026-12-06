package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.BankHoldReconciliationServiceImpl;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link BankHoldReconciliationServiceImpl} (change 4,
 * proposal §2). Each Banco answer's branch, batch isolation, and the
 * keyset-cursor paging logic are exercised in isolation from the job and
 * from real transactions: {@link OrderRepository} and
 * {@link BankHoldQueryClient} are plain mocks, so the query runs with "no
 * active transaction" by construction of this unit test.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class BankHoldReconciliationServiceImplTest {

    private static final int BATCH_SIZE = 50;
    private static final String HOLD_ID = "hld-recon-1";

    /** 15:00 UTC seen from a server in ART (UTC-3), where the local time is 12:00. */
    private static final Clock ART_CLOCK = Clock.fixed(Instant.parse("2026-10-05T15:00:00Z"),
            ZoneId.of("America/Argentina/Cordoba"));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private BankHoldQueryClient bankHoldQueryClient;

    @Mock
    private OrderHoldService orderHoldService;

    private BankHoldReconciliationServiceImpl reconciliationService;

    @BeforeEach
    void setUp() {
        reconciliationService = new BankHoldReconciliationServiceImpl(
                orderRepository, bankHoldQueryClient, orderHoldService, ART_CLOCK, BATCH_SIZE, 300L);
    }

    private OrderEntity orderWithHold(Long id, String holdId) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId("COURSE_PROG4_2026")
                .studentId("usr-student-001")
                .offerId(7L)
                .appliedPrice(new BigDecimal("350.00"))
                .status(OrderStatus.HOLD_GRANTED)
                .holdId(holdId)
                .idempotencyKey("idemp-" + id)
                .createdAt(LocalDateTime.now())
                .updatedAt(LocalDateTime.now())
                .deleted(false)
                .build();
    }

    private BankHoldStatusResponseDto responseWith(BankHoldStatus status) {
        return new BankHoldStatusResponseDto(HOLD_ID, "1", "PURCHASE", new BigDecimal("350.00"), status,
                Instant.now(), null);
    }

    private void mockOnePage(OrderEntity... orders) {
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(orders));
    }

    @Test
    @DisplayName("reconcile compares holdExpiresAt against UTC and the legacy cutoff in the clock's zone")
    void reconcile_shouldCompareHoldExpiryInUtcAndLegacyCutoffInClockZone() {
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of());

        reconciliationService.reconcileLapsedGrantedHolds();

        ArgumentCaptor<LocalDateTime> now = ArgumentCaptor.forClass(LocalDateTime.class);
        ArgumentCaptor<LocalDateTime> legacyCutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(orderRepository).findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), now.capture(),
                legacyCutoff.capture(), anyLong(), eq(Limit.of(BATCH_SIZE)));
        assertEquals(LocalDateTime.of(2026, 10, 5, 15, 0), now.getValue());
        assertEquals(LocalDateTime.of(2026, 10, 5, 11, 55), legacyCutoff.getValue());
    }

    @Test
    @DisplayName("reconcile uses the configured default hold TTL for the legacy null-expiry cutoff")
    void reconcile_shouldUseConfiguredDefaultHoldTtlForLegacyCutoff() {
        BankHoldReconciliationServiceImpl customService = new BankHoldReconciliationServiceImpl(
                orderRepository, bankHoldQueryClient, orderHoldService, ART_CLOCK, BATCH_SIZE, 120L);
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of());

        customService.reconcileLapsedGrantedHolds();

        ArgumentCaptor<LocalDateTime> legacyCutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(orderRepository).findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                legacyCutoff.capture(), anyLong(), eq(Limit.of(BATCH_SIZE)));
        assertEquals(LocalDateTime.of(2026, 10, 5, 11, 58), legacyCutoff.getValue());
    }

    // ---- 4.1: RELEASED expires the granted hold (also covers an expired hold: Banco has no
    // separate EXPIRED status, an expiration is RELEASED with releaseReason=TTL_EXPIRED) ----

    @Test
    @DisplayName("RELEASED expires the granted hold")
    void reconcile_shouldExpireGrantedHold_whenBancoAnswersReleased() {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(responseWith(BankHoldStatus.RELEASED));

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(bankHoldQueryClient).getHoldStatus(HOLD_ID, TestOrganizations.ORG_A);
        verify(orderHoldService, times(1)).expireGrantedHold(1L);
    }

    // ---- 4.2: PENDING is a no-op ----

    @Test
    @DisplayName("PENDING is a no-op, retried next tick")
    void reconcile_shouldNotExpire_whenBancoAnswersPending() {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(responseWith(BankHoldStatus.PENDING));

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(orderHoldService, never()).expireGrantedHold(any());
    }

    // ---- 4.3: COMMITTED is a no-op, logged as an anomaly ----

    @Test
    @DisplayName("COMMITTED is a no-op, logged as an ERROR anomaly")
    void reconcile_shouldNotExpireAndLogError_whenBancoAnswersCommitted(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(responseWith(BankHoldStatus.COMMITTED));

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(true, output.getAll().contains("ERROR"));
    }

    // ---- 4.4: UNKNOWN is a silent no-op ----

    @Test
    @DisplayName("UNKNOWN is a silent no-op: no extra log beyond the client's own WARN")
    void reconcile_shouldNotExpireWithNoExtraLog_whenBancoAnswersUnknown(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(responseWith(BankHoldStatus.UNKNOWN));

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(false, output.getAll().contains("ERROR"));
        assertEquals(false, output.getAll().contains("WARN"));
    }

    // ---- 4.5: transport failure is a no-op, retried next tick, WARN logged ----

    @Test
    @DisplayName("BankHoldUnavailableException is a no-op, retried next tick, WARN logged")
    void reconcile_shouldWarnAndSkip_whenClientThrowsUnavailableException(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenThrow(new BankHoldUnavailableException());

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(true, output.getAll().contains("WARN"));
    }

    @Test
    @DisplayName("A generic RuntimeException from the client is a no-op, retried next tick, WARN logged")
    void reconcile_shouldWarnAndSkip_whenClientThrowsGenericRuntimeException(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenThrow(new IllegalStateException("boom"));

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(true, output.getAll().contains("WARN"));
    }

    // ---- 4.6: BankHoldNotFoundException flagged for manual review ----

    @Test
    @DisplayName("BankHoldNotFoundException is a no-op flagged for manual review with an ERROR log")
    void reconcile_shouldLogErrorAndSkip_whenClientThrowsBankHoldNotFoundException(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        mockOnePage(order);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenThrow(new BankHoldNotFoundException("not found"));

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(true, output.getAll().contains("ERROR"));
    }

    // ---- 4.7: null/blank holdId skipped up front, no Banco call ----

    @Test
    @DisplayName("A null holdId is skipped up front: no client call, ERROR logged")
    void reconcile_shouldSkipAndLogError_whenHoldIdIsNull(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, null);
        mockOnePage(order);

        reconciliationService.reconcileLapsedGrantedHolds();

        verifyNoInteractions(bankHoldQueryClient);
        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(true, output.getAll().contains("ERROR"));
    }

    @Test
    @DisplayName("A blank holdId is skipped up front: no client call, ERROR logged")
    void reconcile_shouldSkipAndLogError_whenHoldIdIsBlank(CapturedOutput output) {
        OrderEntity order = orderWithHold(1L, "");
        mockOnePage(order);

        reconciliationService.reconcileLapsedGrantedHolds();

        verifyNoInteractions(bankHoldQueryClient);
        verify(orderHoldService, never()).expireGrantedHold(any());
        assertEquals(true, output.getAll().contains("ERROR"));
    }

    // ---- 4.8: batch isolation ----

    @Test
    @DisplayName("One order's failure never aborts the batch: all three orders are attempted")
    void reconcile_shouldNotAbortBatch_whenOneOrderFails() {
        OrderEntity first = orderWithHold(1L, "hld-1");
        OrderEntity second = orderWithHold(2L, "hld-2");
        OrderEntity third = orderWithHold(3L, "hld-3");
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(first, second, third));

        when(bankHoldQueryClient.getHoldStatus(eq("hld-1"), any())).thenReturn(responseWith(BankHoldStatus.RELEASED));
        when(bankHoldQueryClient.getHoldStatus(eq("hld-2"), any())).thenThrow(new IllegalStateException("transport failure"));
        when(bankHoldQueryClient.getHoldStatus(eq("hld-3"), any())).thenReturn(responseWith(BankHoldStatus.RELEASED));
        doThrow(new ObjectOptimisticLockingFailureException(OrderEntity.class, 3L))
                .when(orderHoldService).expireGrantedHold(3L);

        reconciliationService.reconcileLapsedGrantedHolds();

        verify(bankHoldQueryClient).getHoldStatus(eq("hld-1"), any());
        verify(bankHoldQueryClient).getHoldStatus(eq("hld-2"), any());
        verify(bankHoldQueryClient).getHoldStatus(eq("hld-3"), any());
        verify(orderHoldService).expireGrantedHold(1L);
        verify(orderHoldService).expireGrantedHold(3L);
        verify(orderHoldService, never()).expireGrantedHold(2L);
    }

    // ---- 4.9/4.10/4.11: keyset cursor ----

    @Test
    @DisplayName("A full page advances the cursor to the last processed id")
    void reconcile_shouldAdvanceCursorToLastId_onAFullPage() {
        List<OrderEntity> fullPage = java.util.stream.LongStream.rangeClosed(1, BATCH_SIZE)
                .mapToObj(id -> orderWithHold(id, "hld-" + id))
                .toList();
        for (OrderEntity order : fullPage) {
            when(bankHoldQueryClient.getHoldStatus(eq(order.getHoldId()), any())).thenReturn(responseWith(BankHoldStatus.PENDING));
        }

        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(fullPage);
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), eq((long) BATCH_SIZE), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of());

        reconciliationService.reconcileLapsedGrantedHolds();
        reconciliationService.reconcileLapsedGrantedHolds();

        ArgumentCaptor<Long> afterIdCaptor = ArgumentCaptor.forClass(Long.class);
        verify(orderRepository, times(2)).findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED),
                any(LocalDateTime.class), any(LocalDateTime.class), afterIdCaptor.capture(), eq(Limit.of(BATCH_SIZE)));
        assertEquals(List.of(0L, (long) BATCH_SIZE), afterIdCaptor.getAllValues());
    }

    @Test
    @DisplayName("A short page resets the cursor to zero")
    void reconcile_shouldResetCursorToZero_onAShortPage() {
        OrderEntity order = orderWithHold(1L, HOLD_ID);
        when(bankHoldQueryClient.getHoldStatus(eq(HOLD_ID), any())).thenReturn(responseWith(BankHoldStatus.PENDING));
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        reconciliationService.reconcileLapsedGrantedHolds();
        reconciliationService.reconcileLapsedGrantedHolds();

        ArgumentCaptor<Long> afterIdCaptor = ArgumentCaptor.forClass(Long.class);
        verify(orderRepository, times(2)).findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED),
                any(LocalDateTime.class), any(LocalDateTime.class), afterIdCaptor.capture(), eq(Limit.of(BATCH_SIZE)));
        assertEquals(List.of(0L, 0L), afterIdCaptor.getAllValues());
    }

    @Test
    @DisplayName("An empty page has no client interactions")
    void reconcile_shouldHaveNoClientInteractions_whenPageIsEmpty() {
        when(orderRepository.findLapsedGrantedHolds(eq(OrderStatus.HOLD_GRANTED), any(LocalDateTime.class),
                any(LocalDateTime.class), anyLong(), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of());

        reconciliationService.reconcileLapsedGrantedHolds();

        verifyNoInteractions(bankHoldQueryClient);
        verifyNoInteractions(orderHoldService);
    }
}
