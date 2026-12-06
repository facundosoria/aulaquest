package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.BankHoldQueryClient;
import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.models.enums.OrderKind;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import ar.edu.utn.frc.tup.p4.repositories.OrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.HoldRequestTimeoutServiceImpl;
import ar.edu.utn.frc.tup.p4.services.impl.HoldRequestTimeoutSettings;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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
import org.springframework.data.domain.Limit;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit coverage for {@link HoldRequestTimeoutServiceImpl} (US-10510, sync-order-holds-recovery):
 * queries Accounting before expiring orders stuck in {@code HOLD_REQUESTED}, recovers active holds,
 * isolates failures per order, and manages keyset cursor round-robin.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class HoldRequestTimeoutServiceImplTest {

    private static final int BATCH_SIZE = 3;
    private static final int TIMEOUT_SECONDS = 300;
    private static final int MAX_UNKNOWN_SECONDS = 900;
    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";

    /** 15:00 UTC seen from a server in ART (UTC-3), where the local time is 12:00. */
    private static final Clock ART_CLOCK = Clock.fixed(Instant.parse("2026-10-17T15:00:00Z"),
            ZoneId.of("America/Argentina/Cordoba"));

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private OrderHoldService orderHoldService;

    @Mock
    private BankHoldQueryClient bankHoldQueryClient;

    private HoldRequestTimeoutServiceImpl service;

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("a batch size below 1 fails the startup")
    void constructor_shouldFailFast_whenTheBatchSizeIsBelowOne(int batchSize) {
        assertThatThrownBy(() -> new HoldRequestTimeoutSettings(batchSize, TIMEOUT_SECONDS, MAX_UNKNOWN_SECONDS, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.hold-request-timeout.batch-size")
                .hasMessageContaining(String.valueOf(batchSize));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    @DisplayName("a timeout duration below 1 second fails the startup")
    void constructor_shouldFailFast_whenTimeoutIsBelowOne(int timeout) {
        assertThatThrownBy(() -> new HoldRequestTimeoutSettings(BATCH_SIZE, timeout, MAX_UNKNOWN_SECONDS, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.hold-request-timeout.timeout-seconds")
                .hasMessageContaining(String.valueOf(timeout));
    }

    @ParameterizedTest
    @ValueSource(ints = {300, 200, 0, -1})
    @DisplayName("max-unknown-seconds must be strictly greater than timeout-seconds")
    void constructor_shouldFailFast_whenMaxUnknownIsLessOrEqualToTimeout(int maxUnknown) {
        assertThatThrownBy(() -> new HoldRequestTimeoutSettings(BATCH_SIZE, TIMEOUT_SECONDS, maxUnknown, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("purchase.hold-request-timeout.max-unknown-seconds")
                .hasMessageContaining("timeout-seconds");
    }

    @Test
    @DisplayName("a batch size of 1 is accepted")
    void constructor_shouldAcceptABatchSizeOfOne() {
        assertThatCode(() -> new HoldRequestTimeoutSettings(1, TIMEOUT_SECONDS, MAX_UNKNOWN_SECONDS, true))
                .doesNotThrowAnyException();
    }

    @BeforeEach
    void setUp() {
        service = new HoldRequestTimeoutServiceImpl(orderRepository, orderHoldService,
                bankHoldQueryClient, ART_CLOCK,
                new HoldRequestTimeoutSettings(BATCH_SIZE, TIMEOUT_SECONDS, MAX_UNKNOWN_SECONDS, true));
    }

    private OrderEntity order(long id) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .status(OrderStatus.HOLD_REQUESTED)
                .idempotencyKey("idemp-" + id)
                .updatedAt(LocalDateTime.ofInstant(ART_CLOCK.instant(), ART_CLOCK.getZone())
                        .minusSeconds(TIMEOUT_SECONDS + 10))
                .build();
    }

    private OrderEntity orderAboveUnknownCap(long id) {
        OrderEntity entity = order(id);
        entity.setUpdatedAt(LocalDateTime.ofInstant(ART_CLOCK.instant(), ART_CLOCK.getZone())
                .minusSeconds(MAX_UNKNOWN_SECONDS + 10));
        return entity;
    }

    private OrderEntity chestOrder(long id) {
        return OrderEntity.builder().organizationId(TestOrganizations.ORG_A)
                .id(id)
                .courseId(COURSE_ID)
                .studentId(STUDENT_ID)
                .orderKind(OrderKind.CHEST)
                .status(OrderStatus.HOLD_REQUESTED)
                .idempotencyKey("idemp-" + id)
                .updatedAt(LocalDateTime.ofInstant(ART_CLOCK.instant(), ART_CLOCK.getZone())
                        .minusSeconds(TIMEOUT_SECONDS + 10))
                .build();
    }

    private BankHoldStatusResponseDto holdResponse(String holdId, String orderId, BankHoldStatus status, Instant expiresAt) {
        return new BankHoldStatusResponseDto(holdId, orderId, "DIRECT_PURCHASE", BigDecimal.TEN, status, expiresAt, null);
    }

    @Test
    @DisplayName("an empty page is a no-op")
    void expireTimedOutHoldRequests_shouldDoNothing_whenNoOrdersAreTimedOut() {
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of());

        service.expireTimedOutHoldRequests();

        verifyNoInteractions(bankHoldQueryClient);
        verifyNoInteractions(orderHoldService);
    }

    @Test
    @DisplayName("Branch 1: PENDING and not expired recovers the order via grant and provision hop")
    void expireTimedOutHoldRequests_shouldGrantAndProvision_whenHoldFoundPendingAndNotExpired() {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        Instant futureExpiry = ART_CLOCK.instant().plusSeconds(300);
        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.PENDING, futureExpiry));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).applyHoldGranted(10L, null, "hld-10", futureExpiry);
        verify(orderHoldService, never()).expireHold(anyLong());
    }

    @Test
    @DisplayName("Branch 1 (expired): PENDING but already expired in Accounting expires the order")
    void expireTimedOutHoldRequests_shouldExpire_whenHoldFoundPendingButExpired() {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        Instant pastExpiry = ART_CLOCK.instant().minusSeconds(10);
        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.PENDING, pastExpiry));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Branch 2: COMMITTED hold logs an ERROR anomaly for manual review and leaves order untouched")
    void expireTimedOutHoldRequests_shouldLogErrorAnomalyAndLeaveUntouched_whenHoldCommitted(CapturedOutput output) {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.COMMITTED, ART_CLOCK.instant().plusSeconds(300)));

        service.expireTimedOutHoldRequests();

        assertThat(output.getAll()).contains("ERROR");
        assertThat(output.getAll()).contains("COMMITTED");
        assertThat(output.getAll()).contains("anomaly for manual review");
        verify(orderHoldService, never()).expireHold(anyLong());
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Branch 3: RELEASED hold expires the order without provisioning")
    void expireTimedOutHoldRequests_shouldExpireOrder_whenHoldReleased() {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.RELEASED, ART_CLOCK.instant().minusSeconds(60)));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Branch 4: 404 (BankHoldNotFoundException) expires the order as today")
    void expireTimedOutHoldRequests_shouldExpireOrder_whenAccountingReturns404NotFound() {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenThrow(new BankHoldNotFoundException("Hold not found for order"));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Branch 5: Accounting unreachable (BankHoldUnavailableException) leaves order untouched for next run")
    void expireTimedOutHoldRequests_shouldWarnAndLeaveUntouched_whenAccountingUnreachable(CapturedOutput output) {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenThrow(new BankHoldUnavailableException("Accounting is down"));

        service.expireTimedOutHoldRequests();

        assertThat(output.getAll()).contains("WARN");
        verify(orderHoldService, never()).expireHold(anyLong());
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Branch 5: Accounting wire status UNKNOWN logs WARN and leaves order untouched for next run")
    void expireTimedOutHoldRequests_shouldWarnAndLeaveUntouched_whenAccountingStatusUnknown(CapturedOutput output) {
        OrderEntity order = order(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.UNKNOWN, ART_CLOCK.instant().plusSeconds(300)));

        service.expireTimedOutHoldRequests();

        assertThat(output.getAll()).contains("WARN");
        verify(orderHoldService, never()).expireHold(anyLong());
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Orders of kind CHEST behave the same: recovered via grant and provision hop")
    void expireTimedOutHoldRequests_shouldRecoverChestOrderIdentically() {
        OrderEntity chest = chestOrder(15L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(chest));

        Instant futureExpiry = ART_CLOCK.instant().plusSeconds(300);
        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "15", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-15", "15", BankHoldStatus.PENDING, futureExpiry));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).applyHoldGranted(15L, null, "hld-15", futureExpiry);
        verify(orderHoldService, never()).expireHold(anyLong());
    }

    @Test
    @DisplayName("with query-accounting off (the default) a timed-out order expires without asking Accounting")
    void expireTimedOutHoldRequests_shouldExpireDirectly_whenQueryAccountingIsOff() {
        service = new HoldRequestTimeoutServiceImpl(orderRepository, orderHoldService,
                bankHoldQueryClient, ART_CLOCK,
                new HoldRequestTimeoutSettings(BATCH_SIZE, TIMEOUT_SECONDS, MAX_UNKNOWN_SECONDS, false));
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order(10L)));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        verifyNoInteractions(bankHoldQueryClient);
    }

    @Test
    @DisplayName("Auctions and goals are not affected: only OrderEntity at HOLD_REQUESTED is processed")
    void expireTimedOutHoldRequests_shouldNotAffectAuctionsOrGoals() {
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of());

        service.expireTimedOutHoldRequests();

        ArgumentCaptor<OrderStatus> statusCaptor = ArgumentCaptor.forClass(OrderStatus.class);
        verify(orderRepository).findTimedOutHoldRequests(statusCaptor.capture(), any(), anyLong(), any());
        assertEquals(OrderStatus.HOLD_REQUESTED, statusCaptor.getValue());
    }

    @Test
    @DisplayName("a failure on one order does not abort the remaining orders of the page")
    void expireTimedOutHoldRequests_shouldIsolateFailures_andProcessRemainingOrders() {
        OrderEntity first = order(10L);
        OrderEntity second = order(11L);
        OrderEntity third = order(12L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(first, second, third));

        // First: 404 -> expires
        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenThrow(new BankHoldNotFoundException("Not found"));
        // Second: optimistic locking error during handling
        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "11", TestOrganizations.ORG_A))
                .thenThrow(new ObjectOptimisticLockingFailureException(OrderEntity.class, 11L));
        // Third: 404 -> expires
        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "12", TestOrganizations.ORG_A))
                .thenThrow(new BankHoldNotFoundException("Not found"));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        verify(orderHoldService, times(1)).expireHold(12L);
    }

    @Test
    @DisplayName("keyset cursor advances to last id on a full page and resets on a short page")
    void expireTimedOutHoldRequests_shouldAdvanceCursorOnFullPage_andResetOnShortPage() {
        List<OrderEntity> fullPage = List.of(order(10L), order(11L), order(12L));
        List<OrderEntity> shortPage = List.of(order(20L));

        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(fullPage, List.of());
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(12L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(shortPage);

        when(bankHoldQueryClient.getHoldByOrder(any(), any(), any(), any()))
                .thenThrow(new BankHoldNotFoundException("Not found"));

        // First tick: full page -> cursor advances to 12
        service.expireTimedOutHoldRequests();
        // Second tick: starts from 12 -> returns short page (size 1) -> cursor resets to 0
        service.expireTimedOutHoldRequests();
        // Third tick: starts from 0 again
        service.expireTimedOutHoldRequests();

        ArgumentCaptor<Long> cursorCaptor = ArgumentCaptor.forClass(Long.class);
        verify(orderRepository, times(3)).findTimedOutHoldRequests(
                eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class), cursorCaptor.capture(), eq(Limit.of(BATCH_SIZE)));

        assertEquals(List.of(0L, 12L, 0L), cursorCaptor.getAllValues());
    }

    @Test
    @DisplayName("cutoff is computed correctly from clock minus timeout seconds")
    void expireTimedOutHoldRequests_shouldComputeCutoffFromClockAndTimeout() {
        when(orderRepository.findTimedOutHoldRequests(any(), any(), anyLong(), any()))
                .thenReturn(List.of());

        service.expireTimedOutHoldRequests();

        ArgumentCaptor<LocalDateTime> cutoffCaptor = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(orderRepository).findTimedOutHoldRequests(
                eq(OrderStatus.HOLD_REQUESTED), cutoffCaptor.capture(), eq(0L), eq(Limit.of(BATCH_SIZE)));

        LocalDateTime expectedCutoff = LocalDateTime.ofInstant(ART_CLOCK.instant(), ART_CLOCK.getZone())
                .minusSeconds(TIMEOUT_SECONDS);
        assertEquals(expectedCutoff, cutoffCaptor.getValue());
    }

    @Test
    @DisplayName("Accounting unreachable above max-unknown-seconds cap expires order with WARN")
    void expireTimedOutHoldRequests_shouldExpireAndWarn_whenAccountingUnreachableAboveCap(CapturedOutput output) {
        OrderEntity order = orderAboveUnknownCap(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenThrow(new BankHoldUnavailableException("Accounting is down"));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        assertThat(output.getAll()).contains("WARN");
        assertThat(output.getAll()).contains("without an answer from Accounting");
    }

    @Test
    @DisplayName("Accounting UNKNOWN above max-unknown-seconds cap expires order with WARN")
    void expireTimedOutHoldRequests_shouldExpireAndWarn_whenAccountingStatusUnknownAboveCap(CapturedOutput output) {
        OrderEntity order = orderAboveUnknownCap(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.UNKNOWN, ART_CLOCK.instant().plusSeconds(300)));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        assertThat(output.getAll()).contains("WARN");
        assertThat(output.getAll()).contains("without an answer from Accounting");
    }

    @Test
    @DisplayName("Empty response from Accounting above max-unknown-seconds cap expires order with WARN")
    void expireTimedOutHoldRequests_shouldExpireAndWarn_whenAccountingResponseEmptyAboveCap(CapturedOutput output) {
        OrderEntity order = orderAboveUnknownCap(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(null);

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(10L);
        assertThat(output.getAll()).contains("WARN");
        assertThat(output.getAll()).contains("without an answer from Accounting");
    }

    @Test
    @DisplayName("COMMITTED hold above max-unknown-seconds cap is still untouched and logs ERROR anomaly")
    void expireTimedOutHoldRequests_shouldLeaveCommittedUntouched_evenAboveCap(CapturedOutput output) {
        OrderEntity order = orderAboveUnknownCap(10L);
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(order));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "10", TestOrganizations.ORG_A))
                .thenReturn(holdResponse("hld-10", "10", BankHoldStatus.COMMITTED, ART_CLOCK.instant().plusSeconds(300)));

        service.expireTimedOutHoldRequests();

        assertThat(output.getAll()).contains("ERROR");
        assertThat(output.getAll()).contains("COMMITTED");
        verify(orderHoldService, never()).expireHold(anyLong());
        verify(orderHoldService, never()).applyHoldGranted(anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("Chest orders above max-unknown-seconds cap expire and log WARN")
    void expireTimedOutHoldRequests_shouldExpireChestOrder_whenAccountingUnreachableAboveCap(CapturedOutput output) {
        OrderEntity chest = chestOrder(15L);
        chest.setUpdatedAt(LocalDateTime.ofInstant(ART_CLOCK.instant(), ART_CLOCK.getZone())
                .minusSeconds(MAX_UNKNOWN_SECONDS + 10));
        when(orderRepository.findTimedOutHoldRequests(eq(OrderStatus.HOLD_REQUESTED), any(LocalDateTime.class),
                eq(0L), eq(Limit.of(BATCH_SIZE))))
                .thenReturn(List.of(chest));

        when(bankHoldQueryClient.getHoldByOrder(COURSE_ID, STUDENT_ID, "15", TestOrganizations.ORG_A))
                .thenThrow(new BankHoldUnavailableException("Accounting unavailable"));

        service.expireTimedOutHoldRequests();

        verify(orderHoldService, times(1)).expireHold(15L);
        assertThat(output.getAll()).contains("without an answer from Accounting");
    }
}
