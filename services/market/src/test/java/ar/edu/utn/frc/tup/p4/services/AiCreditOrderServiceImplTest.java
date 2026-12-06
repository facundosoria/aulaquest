package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.clients.LlmCreditMarketClient;
import ar.edu.utn.frc.tup.p4.configs.AiCreditsProperties;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureConstants;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderClosureResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmOrderDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmPoolDto;
import ar.edu.utn.frc.tup.p4.dtos.llm.LlmReserveRequestDto;
import ar.edu.utn.frc.tup.p4.entities.AiCreditOrderEntity;
import ar.edu.utn.frc.tup.p4.exceptions.LlmCreditMarketException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ar.edu.utn.frc.tup.p4.models.AiCreditClosureEvidence;
import ar.edu.utn.frc.tup.p4.models.AiCreditReservationCommand;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditDeliveryStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditRefundStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditReservationStatus;
import ar.edu.utn.frc.tup.p4.models.enums.AiCreditSourceType;
import ar.edu.utn.frc.tup.p4.repositories.AiCreditOrderRepository;
import ar.edu.utn.frc.tup.p4.services.impl.AiCreditOrderServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("AiCreditOrderServiceImpl: LLM credit order domain lifecycle")
class AiCreditOrderServiceImplTest {

    private static final UUID ORG_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String COURSE_ID = "course-ai-101";
    private static final String STUDENT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID LLM_ORDER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID POOL_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final UUID RESERVATION_ID = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final String HOLD_ID = "hold-test-999";

    @Mock
    private AiCreditOrderRepository repository;

    @Mock
    private LlmCreditMarketClient llmClient;

    @Mock
    private AiCreditRefundService refundService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AiCreditsProperties properties;
    private AiCreditOrderServiceImpl service;
    private final AtomicLong idGenerator = new AtomicLong(100L);

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(mock(TransactionStatus.class));

        properties = new AiCreditsProperties();
        properties.getRetry().setInitialDelay(Duration.ofSeconds(1));
        properties.getRetry().setMaxAttempts(3);

        TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
        service = new AiCreditOrderServiceImpl(repository, llmClient, properties, transactionTemplate, refundService);

        lenient().when(repository.save(any(AiCreditOrderEntity.class))).thenAnswer(invocation -> {
            AiCreditOrderEntity entity = invocation.getArgument(0);
            if (entity.getId() == null) {
                entity.setId(idGenerator.incrementAndGet());
            }
            return entity;
        });
    }

    private AiCreditReservationCommand command() {
        return new AiCreditReservationCommand(
                ORG_ID, COURSE_ID, STUDENT_ID, LLM_ORDER_ID,
                AiCreditSourceType.ORDER, "1", "10", POOL_ID, 50
        );
    }

    private LlmOrderDto buildOrderDto(String resStatus, String delStatus, String rejCode) {
        return new LlmOrderDto(
                "b8-candidate-1", LLM_ORDER_ID, RESERVATION_ID, POOL_ID,
                ORG_ID, COURSE_ID, UUID.fromString(STUDENT_ID), 50,
                resStatus, delStatus, rejCode, 1L, null
        );
    }

    @Test
    @DisplayName("reserve: succeeds and records RESERVED status")
    void reserve_succeedsAndRecordsReserved() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenReturn(buildOrderDto("RESERVED", "NOT_REQUESTED", null));

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RESERVED);
        assertThat(result.getReservationId()).isEqualTo(RESERVATION_ID);
        verify(llmClient).reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class));
    }

    @Test
    @DisplayName("reserve: returns REJECTED when LLM service responds with REJECTED (insufficient capacity)")
    void reserve_returnsRejected_whenLlmRejects() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenReturn(buildOrderDto("REJECTED", "NOT_REQUESTED", "INSUFFICIENT_CAPACITY"));

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.REJECTED);
        assertThat(result.getLastErrorCode()).isEqualTo("INSUFFICIENT_CAPACITY");
    }

    @Test
    @DisplayName("reserve: returns REJECTED when LLM service throws capacity_pool_closed")
    void reserve_returnsRejected_whenPoolClosed() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenThrow(new LlmCreditMarketException("Pool closed", "capacity_pool_closed", 409, false, false));

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.REJECTED);
        assertThat(result.getLastErrorCode()).isEqualTo("capacity_pool_closed");
    }

    @Test
    @DisplayName("reserve: on outcomeUnknown, queries getOrder and adopts result when present")
    void reserve_onOutcomeUnknown_queriesGetOrderAndResolves() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenThrow(new LlmCreditMarketException("Timeout", "credit_market_unavailable", 503, true, true));
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID))
                .thenReturn(Optional.of(buildOrderDto("RESERVED", "NOT_REQUESTED", null)));

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RESERVED);
        verify(llmClient).getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID);
    }

    @Test
    @DisplayName("reserve: on outcomeUnknown and getOrder empty (404), retries reserve idempotently")
    void reserve_onOutcomeUnknownAndGetOrderEmpty_retriesReserve() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenThrow(new LlmCreditMarketException("Timeout", "credit_market_unavailable", 503, true, true))
                .thenReturn(buildOrderDto("RESERVED", "NOT_REQUESTED", null));
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID)).thenReturn(Optional.empty());

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RESERVED);
        verify(llmClient, times(2)).reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class));
    }

    @Test
    @DisplayName("reserve: returns existing entity when already resolved (idempotency by llm_order_id)")
    void reserve_returnsExisting_whenAlreadyResolved() {
        AiCreditOrderEntity existing = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(existing));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result).isSameAs(existing);
        verify(llmClient, never()).reserve(any(), any());
    }

    @Test
    @DisplayName("isDeliverable: returns true when pool is OPEN and restricted_credits is zero")
    void isDeliverable_returnsTrue_whenOpenAndNotRestricted() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .capacityPoolId(POOL_ID)
                .build();
        LlmPoolDto pool = new LlmPoolDto(
                "b8-candidate-1", POOL_ID, "OPEN", 1L, "CREDITS_V1",
                1000000L, 500000L, 10000L, 0L, 50000L,
                50, 10000, null, null
        );
        when(llmClient.getPool(ORG_ID, COURSE_ID, POOL_ID)).thenReturn(pool);

        assertThat(service.isDeliverable(entity)).isTrue();
    }

    @Test
    @DisplayName("isDeliverable: returns false when restricted_credits > 0")
    void isDeliverable_returnsFalse_whenRestricted() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .capacityPoolId(POOL_ID)
                .build();
        LlmPoolDto pool = new LlmPoolDto(
                "b8-candidate-1", POOL_ID, "OPEN", 1L, "CREDITS_V1",
                1000000L, 500000L, 10000L, 500L, 50000L,
                50, 10000, null, null
        );
        when(llmClient.getPool(ORG_ID, COURSE_ID, POOL_ID)).thenReturn(pool);

        assertThat(service.isDeliverable(entity)).isFalse();
    }

    @Test
    @DisplayName("isDeliverable: returns false when pool state is CLOSED")
    void isDeliverable_returnsFalse_whenClosed() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .capacityPoolId(POOL_ID)
                .build();
        LlmPoolDto pool = new LlmPoolDto(
                "b8-candidate-1", POOL_ID, "CLOSED", 1L, "CREDITS_V1",
                1000000L, 0L, 0L, 0L, 50000L,
                50, 0, null, null
        );
        when(llmClient.getPool(ORG_ID, COURSE_ID, POOL_ID)).thenReturn(pool);

        assertThat(service.isDeliverable(entity)).isFalse();
    }

    @Test
    @DisplayName("requestDelivery: successfully delivers and marks DELIVERED")
    void requestDelivery_success() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenReturn(buildOrderDto("DELIVERED", "DELIVERED", null));

        service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.DELIVERED);
        verify(llmClient).deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID);
    }

    @Test
    @DisplayName("requestDelivery: on retryable error (payment_held), schedules next attempt and stays PENDING")
    void requestDelivery_onRetryableError_schedulesRetry() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .attempts(0)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("Payment held", "payment_held", 422, true, false));

        service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
        assertThat(entity.getAttempts()).isEqualTo(1);
        assertThat(entity.getNextAttemptAt()).isNotNull();
        assertThat(entity.getLastErrorCode()).isEqualTo("payment_held");
    }

    @Test
    @DisplayName("requestDelivery: on non-retryable error, marks FAILED with manual reconciliation required")
    void requestDelivery_onNonRetryableError_marksFailed() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .attempts(0)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("Payment released", "payment_released", 422, false, false));

        service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
        assertThat(entity.getLastErrorCode()).isEqualTo("payment_released");
    }

    @Test
    @DisplayName("requestDelivery: when max attempts reached, marks FAILED with manual reconciliation required")
    void requestDelivery_whenMaxAttemptsReached_marksFailed() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .attempts(2) // next attempt will be 3 == maxAttempts
                .deliveryStatus(AiCreditDeliveryStatus.PENDING)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("Service unavailable", "credit_market_unavailable", 503, true, true));

        service.requestDelivery(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.FAILED);
        assertThat(entity.getAttempts()).isEqualTo(3);
    }

    @Test
    @DisplayName("requestCancellation: cancels reservation successfully")
    void requestCancellation_success() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .holdId(HOLD_ID)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(llmClient.cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenReturn(buildOrderDto("CANCELLED", "NOT_REQUESTED", null));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.CANCELLED);
        verify(llmClient).cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID);
    }

    @Test
    @DisplayName("requestCancellation: when LLM returns payment_committed, switches to delivery")
    void requestCancellation_whenPaymentCommitted_switchesToDelivery() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .holdId(HOLD_ID)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("Payment committed", "payment_committed", 409, false, false));
        when(llmClient.deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenReturn(buildOrderDto("DELIVERED", "DELIVERED", null));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
        verify(llmClient).deliver(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID);
    }

    @Test
    @DisplayName("reserve: when getOrder and retried reserve fail with outcomeUnknown, leaves PENDING")
    void reserve_whenBothGetOrderAndPutRetryFailWithOutcomeUnknown_leavesPending() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenThrow(new LlmCreditMarketException("Initial timeout", "credit_market_unavailable", 503, true, true))
                .thenThrow(new LlmCreditMarketException("Retry timeout", "credit_market_unavailable", 503, true, true));
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID)).thenReturn(Optional.empty());

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.PENDING);
        assertThat(result.getLastErrorCode()).isEqualTo("credit_market_unavailable");
    }

    @Test
    @DisplayName("reserve: when studentId is not a valid UUID, rejects immediately with invalid_student_id")
    void reserve_whenStudentIdNotUuid_rejectsImmediately() {
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.empty());

        AiCreditReservationCommand invalidCmd = new AiCreditReservationCommand(
                ORG_ID, COURSE_ID, "not-a-valid-uuid", LLM_ORDER_ID,
                AiCreditSourceType.ORDER, "1", "10", POOL_ID, 50
        );

        AiCreditOrderEntity savedEntity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationStatus(AiCreditReservationStatus.PENDING)
                .build();
        when(repository.findById(any())).thenReturn(Optional.of(savedEntity));

        AiCreditOrderEntity result = service.reserve(invalidCmd);

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.REJECTED);
        assertThat(result.getLastErrorCode()).isEqualTo("invalid_student_id");
        verify(llmClient, never()).reserve(any(), any());
    }

    @Test
    @DisplayName("requestCancellation: skips LLM call when reservationId is null")
    void requestCancellation_skipsLlmCall_whenReservationIdNull() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationId(null)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        verify(llmClient, never()).cancel(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("requestCancellation: skips LLM call when reservationStatus is not RESERVED")
    void requestCancellation_skipsLlmCall_whenStatusNotReserved() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .reservationId(RESERVATION_ID)
                .reservationStatus(AiCreditReservationStatus.CANCELLED)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        verify(llmClient, never()).cancel(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("requestCancellation: on payment_held, schedules retry and keeps RESERVED")
    void requestCancellation_onPaymentHeld_schedulesRetry() {
        AiCreditOrderEntity entity = AiCreditOrderEntity.builder()
                .id(1L)
                .llmOrderId(LLM_ORDER_ID)
                .organizationId(ORG_ID)
                .courseId(COURSE_ID)
                .reservationId(RESERVATION_ID)
                .holdId(HOLD_ID)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED)
                .attempts(0)
                .build();
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(llmClient.cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("Payment held", "payment_held", 422, false, false));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RESERVED);
        assertThat(entity.getAttempts()).isEqualTo(1);
        assertThat(entity.getNextAttemptAt()).isNotNull();
        assertThat(entity.getLastErrorCode()).isEqualTo("payment_held");
    }

    private AiCreditOrderEntity reserved(int attempts) {
        return AiCreditOrderEntity.builder()
                .id(1L).llmOrderId(LLM_ORDER_ID).organizationId(ORG_ID).courseId(COURSE_ID)
                .reservationId(RESERVATION_ID).holdId(HOLD_ID).sourceType(AiCreditSourceType.ORDER)
                .reservationStatus(AiCreditReservationStatus.RESERVED)
                .deliveryStatus(AiCreditDeliveryStatus.NOT_REQUESTED).attempts(attempts).build();
    }

    @Test
    @DisplayName("requestCancellation: once attempts run out, leaves the reservation for manual reconciliation")
    void requestCancellation_givesUpAfterMaxAttempts() {
        AiCreditOrderEntity entity = reserved(2);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(llmClient.cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("no hold", "payment_unverifiable", 503, true, false));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RECONCILIATION_REQUIRED);
        assertThat(entity.getAttempts()).isEqualTo(3);
        assertThat(entity.getNextAttemptAt()).isNull();
    }

    @Test
    @DisplayName("requestCancellation: a non-retryable refusal is never taken as cancelled")
    void requestCancellation_nonRetryableErrorNeedsReconciliation() {
        AiCreditOrderEntity entity = reserved(0);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(llmClient.cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID))
                .thenThrow(new LlmCreditMarketException("conflict", "order_state_conflict", 409, false, false));

        service.requestCancellation(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RECONCILIATION_REQUIRED);
    }

    @Test
    @DisplayName("requestCancellation: a pending reservation that LLM did make is resolved and then cancelled")
    void requestCancellation_resolvesPendingReservationThenCancels() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setReservationStatus(AiCreditReservationStatus.PENDING);
        entity.setReservationId(null);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID))
                .thenReturn(Optional.of(buildOrderDto("RESERVED", "NOT_REQUESTED", null)));

        service.requestCancellation(LLM_ORDER_ID, null);

        verify(llmClient).cancel(ORG_ID, COURSE_ID, LLM_ORDER_ID, RESERVATION_ID, HOLD_ID);
        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.CANCELLED);
    }

    @Test
    @DisplayName("requestCancellation: a pending reservation LLM never saw ends rejected, with nothing to cancel")
    void requestCancellation_pendingReservationUnknownToLlmIsRejected() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setReservationStatus(AiCreditReservationStatus.PENDING);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID)).thenReturn(Optional.empty());

        service.requestCancellation(LLM_ORDER_ID, null);

        verify(llmClient, never()).cancel(any(), any(), any(), any(), any());
        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.REJECTED);
        assertThat(entity.getNextAttemptAt()).isNull();
    }

    @Test
    @DisplayName("requestCancellation: when LLM cannot say what happened, the lookup is retried later")
    void requestCancellation_pendingLookupFailureIsRetried() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setReservationStatus(AiCreditReservationStatus.PENDING);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID))
                .thenThrow(new LlmCreditMarketException("timeout", "timeout", null, true, true));

        service.requestCancellation(LLM_ORDER_ID, null);

        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.PENDING);
        assertThat(entity.getAttempts()).isEqualTo(1);
        assertThat(entity.getNextAttemptAt()).isNotNull();
    }

    @Test
    @DisplayName("reserve: an unknown outcome on a purchase schedules the job to resolve it")
    void reserve_unknownOutcomeSchedulesReconciliation() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setReservationStatus(AiCreditReservationStatus.PENDING);
        entity.setReservationId(null);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        LlmCreditMarketException unknown = new LlmCreditMarketException("timeout", "timeout", null, true, true);
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class))).thenThrow(unknown);
        when(llmClient.getOrder(ORG_ID, COURSE_ID, LLM_ORDER_ID)).thenThrow(unknown);

        AiCreditOrderEntity result = service.reserve(command());

        assertThat(result.getReservationStatus()).isEqualTo(AiCreditReservationStatus.PENDING);
        assertThat(result.getNextAttemptAt()).isNotNull();
    }

    @Test
    @DisplayName("reserve: without a service token nothing leaves Mercado, so the reservation is rejected")
    void reserve_serviceTokenUnavailableRejects() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setReservationStatus(AiCreditReservationStatus.PENDING);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenThrow(new ServiceTokenUnavailableException("no token"));

        assertThat(service.reserve(command()).getReservationStatus()).isEqualTo(AiCreditReservationStatus.REJECTED);
    }

    @Test
    @DisplayName("reserve: an unknown LLM status is kept PENDING, never taken as reserved")
    void reserve_unknownStatusIsPending() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setReservationStatus(AiCreditReservationStatus.PENDING);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));
        when(repository.findById(1L)).thenReturn(Optional.of(entity));
        when(llmClient.reserve(eq(LLM_ORDER_ID), any(LlmReserveRequestDto.class)))
                .thenReturn(buildOrderDto("SOMETHING_NEW", "NOT_REQUESTED", null));

        assertThat(service.reserve(command()).getReservationStatus()).isEqualTo(AiCreditReservationStatus.PENDING);
    }

    @Test
    @DisplayName("checkDeliverable: an unreadable pool is unknown, not undeliverable")
    void checkDeliverable_unknownWhenPoolUnreadable() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setCapacityPoolId(POOL_ID);
        when(llmClient.getPool(ORG_ID, COURSE_ID, POOL_ID))
                .thenThrow(new LlmCreditMarketException("down", "llm_down", 503, true, false));

        assertThat(service.checkDeliverable(entity)).isEmpty();
        assertThat(service.isDeliverable(entity)).isFalse();
    }

    @Test
    @DisplayName("scheduleCancellation: only marks a reserved, undelivered order for the job")
    void scheduleCancellation_marksReservedOrderForTheJob() {
        AiCreditOrderEntity entity = reserved(0);
        entity.setHoldId(null);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        service.scheduleCancellation(LLM_ORDER_ID, HOLD_ID);

        assertThat(entity.getNextAttemptAt()).isNotNull();
        assertThat(entity.getHoldId()).isEqualTo(HOLD_ID);
        verifyNoInteractions(llmClient);

        AiCreditOrderEntity delivered = reserved(0);
        delivered.setReservationStatus(AiCreditReservationStatus.DELIVERED);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(delivered));
        service.scheduleCancellation(LLM_ORDER_ID, HOLD_ID);
        assertThat(delivered.getNextAttemptAt()).isNull();
    }

    @Test
    @DisplayName("scheduleDelivery: marks the delivery pending and due now, without calling LLM")
    void scheduleDelivery_marksDeliveryDue() {
        AiCreditOrderEntity entity = reserved(0);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        service.scheduleDelivery(LLM_ORDER_ID, "hold-new", null);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.PENDING);
        assertThat(entity.getNextAttemptAt()).isNotNull();
        assertThat(entity.getHoldId()).isEqualTo("hold-new");
        verifyNoInteractions(llmClient);
    }

    @Test
    @DisplayName("closeOrder: when closure flag is disabled, does nothing")
    void closeOrder_closureDisabled_doesNothing() {
        properties.getClosure().setEnabled(false);

        service.closeOrder(LLM_ORDER_ID);

        verifyNoInteractions(llmClient, refundService);
    }

    @Test
    @DisplayName("closeOrder Outcome 1 (200): closes in LLM, stores evidence, and requests refund")
    void closeOrder_outcome1_success_requestsRefund() {
        properties.getClosure().setEnabled(true);
        AiCreditOrderEntity entity = reserved(0);
        entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        entity.setHoldId(HOLD_ID);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        java.time.Instant now = java.time.Instant.parse("2026-11-06T12:00:00Z");
        LlmOrderClosureResponseDto response = new LlmOrderClosureResponseDto(
                LLM_ORDER_ID, RESERVATION_ID, LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED, now);
        when(llmClient.closeOrder(eq(ORG_ID), eq(LLM_ORDER_ID), any(LlmOrderClosureRequestDto.class)))
                .thenReturn(response);

        service.closeOrder(LLM_ORDER_ID);

        assertThat(entity.getLlmOrderStatus()).isEqualTo(LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED);
        assertThat(entity.getLlmClosedAt()).isEqualTo(java.time.LocalDateTime.of(2026, 11, 6, 12, 0, 0));
        assertThat(entity.getLastErrorCode()).isNull();
        verify(refundService).requestRefund(eq(LLM_ORDER_ID), any(AiCreditClosureEvidence.class));
    }

    @Test
    @DisplayName("closeOrder Outcome 2 (409 order_already_delivered): marks delivered, does not refund")
    void closeOrder_outcome2_alreadyDelivered_marksDelivered() {
        properties.getClosure().setEnabled(true);
        AiCreditOrderEntity entity = reserved(0);
        entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        entity.setHoldId(HOLD_ID);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        LlmCreditMarketException ex = new LlmCreditMarketException(
                "Order delivered", LlmOrderClosureConstants.CODE_ORDER_ALREADY_DELIVERED, 409, false, false);
        when(llmClient.closeOrder(eq(ORG_ID), eq(LLM_ORDER_ID), any(LlmOrderClosureRequestDto.class)))
                .thenThrow(ex);

        service.closeOrder(LLM_ORDER_ID);

        assertThat(entity.getDeliveryStatus()).isEqualTo(AiCreditDeliveryStatus.DELIVERED);
        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.DELIVERED);
        assertThat(entity.getRefundStatus()).isNull();
        assertThat(entity.getLastErrorCode()).isNull();
        verify(refundService, never()).requestRefund(any(), any());
    }

    @Test
    @DisplayName("closeOrder Outcome 3 (retryable error): leaves order for next tick")
    void closeOrder_outcome3_retryableError_leavesForNextTick() {
        properties.getClosure().setEnabled(true);
        AiCreditOrderEntity entity = reserved(0);
        entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        entity.setHoldId(HOLD_ID);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        LlmCreditMarketException ex = new LlmCreditMarketException(
                "Unavailable", "credit_market_unavailable", 503, true, true);
        when(llmClient.closeOrder(eq(ORG_ID), eq(LLM_ORDER_ID), any(LlmOrderClosureRequestDto.class)))
                .thenThrow(ex);

        service.closeOrder(LLM_ORDER_ID);

        assertThat(entity.getRefundStatus()).isEqualTo(AiCreditRefundStatus.CLOSURE_REQUIRED);
        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RESERVED);
        assertThat(entity.getLastErrorCode()).isEqualTo("credit_market_unavailable");
        verify(refundService, never()).requestRefund(any(), any());
    }

    @Test
    @DisplayName("closeOrder Outcome 4 (other non-retryable error): gives up and marks RECONCILIATION_REQUIRED")
    void closeOrder_outcome4_nonRetryableError_marksReconciliationRequired() {
        properties.getClosure().setEnabled(true);
        AiCreditOrderEntity entity = reserved(0);
        entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        entity.setHoldId(HOLD_ID);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        LlmCreditMarketException ex = new LlmCreditMarketException(
                "Invalid request", "invalid_request", 400, false, false);
        when(llmClient.closeOrder(eq(ORG_ID), eq(LLM_ORDER_ID), any(LlmOrderClosureRequestDto.class)))
                .thenThrow(ex);

        service.closeOrder(LLM_ORDER_ID);

        assertThat(entity.getReservationStatus()).isEqualTo(AiCreditReservationStatus.RECONCILIATION_REQUIRED);
        assertThat(entity.getLastErrorCode()).isEqualTo("invalid_request");
        verify(refundService, never()).requestRefund(any(), any());
    }

    @Test
    @DisplayName("closeOrder is idempotent: if already closed in LLM, uses persisted evidence and does not call LLM again")
    void closeOrder_idempotent_usesPersistedEvidence() {
        properties.getClosure().setEnabled(true);
        properties.getRefund().setEnabled(true);

        AiCreditOrderEntity entity = reserved(0);
        entity.setDeliveryStatus(AiCreditDeliveryStatus.FAILED);
        entity.setRefundStatus(AiCreditRefundStatus.CLOSURE_REQUIRED);
        entity.setLlmOrderStatus(LlmOrderClosureConstants.STATE_CLOSED_UNDELIVERED);
        entity.setLlmClosedAt(java.time.LocalDateTime.of(2026, 11, 6, 12, 0, 0));
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        service.closeOrder(LLM_ORDER_ID);

        verifyNoInteractions(llmClient);
        verify(refundService).requestRefund(eq(LLM_ORDER_ID), any(AiCreditClosureEvidence.class));
    }

    @Test
    @DisplayName("closeOrder skips order if refund is already REQUESTED or REFUNDED")
    void closeOrder_skipsIfAlreadyRefundedOrRequested() {
        properties.getClosure().setEnabled(true);
        AiCreditOrderEntity entity = reserved(0);
        entity.setRefundStatus(AiCreditRefundStatus.REQUESTED);
        when(repository.findByLlmOrderId(LLM_ORDER_ID)).thenReturn(Optional.of(entity));

        service.closeOrder(LLM_ORDER_ID);

        verifyNoInteractions(llmClient, refundService);
    }
}
